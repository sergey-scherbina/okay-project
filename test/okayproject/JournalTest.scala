package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

class JournalTest extends munit.FunSuite:
  private def withTemp[A](body: Path => A): A =
    val dir = Files.createTempDirectory("okay-journal-test")
    try body(dir)
    finally
      Files
        .walk(dir)
        .sorted(java.util.Comparator.reverseOrder())
        .iterator()
        .asScala
        .foreach(Files.deleteIfExists)

  test("init and append keep the hash chain valid") {
    withTemp { root =>
      assert(Journal.init(root, "demo", "test").isRight)
      assert(Journal.append(root, "test", "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("api"))).isRight)
      val journal = Journal.parse(root).toOption.get
      assertEquals(journal.events.map(_.seq), Vector(0L, 1L))
      assertEquals(journal.events(1).prev, Util.sha256Hex(journal.lines(0)))
    }
  }

  test("tampering with an earlier line breaks the chain") {
    withTemp { root =>
      assert(Journal.init(root, "demo", "test").isRight)
      assert(Journal.append(root, "test", "note.add", J.obj("note" -> J.str("n1"), "text" -> J.str("hi"))).isRight)
      val file = Journal.file(root)
      val lines = new String(Files.readAllBytes(file), UTF_8).split("\n", -1)
      lines(0) = lines(0).replace("demo", "evil")
      Files.write(file, lines.mkString("\n").getBytes(UTF_8))
      assert(Journal.parse(root).isLeft)
    }
  }

  test("a rejected event is not written") {
    withTemp { root =>
      assert(Journal.init(root, "demo", "test").isRight)
      val result = Journal.append(
        root,
        "test",
        "repo.remove",
        J.obj("repo" -> J.str("nope")),
        (events, event) =>
          Fold.fold(events).left.map(_.message).flatMap(st => Fold.applyTo(st, event).left.map(_.message)).map(_ => ())
      )
      assert(result.isLeft)
      assertEquals(Journal.parse(root).toOption.get.events.size, 1)
    }
  }

  test("findRoot walks up from a nested directory") {
    withTemp { root =>
      assert(Journal.init(root, "demo", "test").isRight)
      val nested = root.resolve("a/b/c")
      Files.createDirectories(nested)
      assertEquals(Journal.findRoot(nested), Some(root.toAbsolutePath.normalize))
    }
  }
