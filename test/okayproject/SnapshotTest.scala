package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

class SnapshotTest extends munit.FunSuite:
  private def withTemp[A](body: Path => A): A =
    val dir = Files.createTempDirectory("okay-snapshot-test")
    try body(dir)
    finally
      Files
        .walk(dir)
        .sorted(java.util.Comparator.reverseOrder())
        .iterator()
        .asScala
        .foreach(Files.deleteIfExists)

  private def setup(root: Path): Journal =
    assert(Journal.init(root, "demo", "test").isRight)
    assert(Journal.append(root, "test", "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("api"))).isRight)
    assert(Journal.append(root, "test", "task.open", J.obj("task" -> J.str("t1"), "title" -> J.str("T"))).isRight)
    Journal.parse(root).toOption.get

  test("a snapshot round trips and matches the full fold") {
    withTemp { root =>
      val journal = setup(root)
      val state = Fold.fold(journal.events).toOption.get
      assert(Snapshot.write(root, journal, state).isRight)
      assertEquals(Snapshot.read(root, journal), Some(state))
      assertEquals(Journal.loadState(root), Right(state))
    }
  }

  test("a snapshot is used for its prefix and the tail is replayed") {
    withTemp { root =>
      val journal = setup(root)
      Snapshot.write(root, journal, Fold.fold(journal.events).toOption.get)
      assert(Journal.append(root, "test", "note.add", J.obj("note" -> J.str("n1"), "text" -> J.str("hi"))).isRight)
      val updated = Journal.parse(root).toOption.get
      val expected = Fold.fold(updated.events)
      assertEquals(Journal.loadState(root), expected.left.map(_.render))
      assertEquals(expected.toOption.get.notes.size, 1)
    }
  }

  test("a corrupt snapshot is ignored") {
    withTemp { root =>
      val journal = setup(root)
      Snapshot.write(root, journal, Fold.fold(journal.events).toOption.get)
      Files.write(Snapshot.file(root), "{not json".getBytes(UTF_8))
      assertEquals(Snapshot.read(root, journal), None)
      assertEquals(Journal.loadState(root), Fold.fold(journal.events).left.map(_.render))
    }
  }

  test("a snapshot whose line hash no longer matches is ignored") {
    withTemp { root =>
      val journal = setup(root)
      Snapshot.write(root, journal, Fold.fold(journal.events).toOption.get)
      val file = Snapshot.file(root)
      val text = new String(Files.readAllBytes(file), UTF_8).replace("\"lineHash\":\"", "\"lineHash\":\"0")
      Files.write(file, text.getBytes(UTF_8))
      assertEquals(Snapshot.read(root, journal), None)
    }
  }

  test("the full state codec keeps every field") {
    def ev(seq: Long, tpe: String, data: J): Event =
      Event(seq, "2026-01-01T00:00:00Z", "test", tpe, data, "")
    val events = Vector(
      ev(0, "project.init", J.obj("name" -> J.str("demo"))),
      ev(
        1,
        "repo.add",
        J.obj(
          "repo" -> J.str("api"),
          "path" -> J.str("api"),
          "kind" -> J.str("git"),
          "url" -> J.str("https://example.test/api.git"),
          "defaultBranch" -> J.str("main")
        )
      ),
      ev(
        2,
        "worktree.add",
        J.obj(
          "worktree" -> J.str("w1"),
          "repo" -> J.str("api"),
          "path" -> J.str("wt"),
          "branch" -> J.str("feature/x"),
          "purpose" -> J.str("login")
        )
      ),
      ev(3, "task.open", J.obj("task" -> J.str("t1"), "title" -> J.str("T"), "worktree" -> J.str("w1"))),
      ev(4, "task.close", J.obj("task" -> J.str("t1"), "outcome" -> J.str("done"))),
      ev(5, "session.start", J.obj("session" -> J.str("s1"), "agent" -> J.str("claude"), "task" -> J.str("t1"))),
      ev(6, "session.end", J.obj("session" -> J.str("s1"), "summary" -> J.str("ok"))),
      ev(7, "note.add", J.obj("note" -> J.str("n1"), "text" -> J.str("note"), "tags" -> J.arr(J.str("a")), "scope" -> J.str("x"))),
      ev(8, "doc.put", J.obj("doc" -> J.str("d1"), "kind" -> J.str("issue"), "title" -> J.str("D"), "path" -> J.str("issues/d1.md"), "body" -> J.str("body"))),
      ev(9, "doc.close", J.obj("doc" -> J.str("d1"), "outcome" -> J.str("closed")))
    )
    val state = Fold.fold(events).toOption.get
    val decoded = Codec.stateFromCacheJson(J.parse(J.render(Codec.stateToCacheJson(state))).toOption.get)
    assertEquals(decoded, Right(state))
  }
