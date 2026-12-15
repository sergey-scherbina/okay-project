package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

class ArchiveTest extends munit.FunSuite:
  private def withTemp[A](body: Path => A): A =
    val dir = Files.createTempDirectory("okay-archive-test")
    try body(dir)
    finally
      Files
        .walk(dir)
        .sorted(java.util.Comparator.reverseOrder())
        .iterator()
        .asScala
        .foreach(Files.deleteIfExists)

  private def readText(path: Path): String = new String(Files.readAllBytes(path), UTF_8)

  private def replaceField(json: J, key: String, value: J): J = json match
    case J.Obj(fields) => J.Obj(fields.filterNot(_._1 == key) :+ (key -> value))
    case other         => other

  test("export then import restores the journal and the files") {
    withTemp { a =>
      assert(Journal.init(a, "demo", "test").isRight)
      assert(Journal.append(a, "test", "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("api"))).isRight)
      Files.createDirectories(Journal.dir(a).resolve("issues"))
      Files.write(Journal.dir(a).resolve("issues/x.md"), "hello".getBytes(UTF_8))
      val exported = Archive.build(a).toOption.get
      assertEquals(exported.events, 2)
      assertEquals(exported.files, 1)

      withTemp { b =>
        val restored = Archive.restore(b, exported.json)
        assert(restored.isRight, restored.toString)
        assertEquals(restored.toOption.get.project, "demo")
        assertEquals(readText(Journal.file(b)), readText(Journal.file(a)))
        assertEquals(readText(Journal.dir(b).resolve("issues/x.md")), "hello")
        val original = Fold.fold(Journal.parse(a).toOption.get.events)
        assertEquals(Journal.loadState(b), original.left.map(_.render))
      }
    }
  }

  test("binary artifacts are not exported") {
    withTemp { a =>
      Journal.init(a, "demo", "test")
      Files.createDirectories(Journal.dir(a).resolve("bin"))
      Files.write(Journal.dir(a).resolve("bin/okay-local"), Array[Byte](0, 1, 2, 3))
      val exported = Archive.build(a).toOption.get
      assertEquals(exported.files, 0)
    }
  }

  test("import refuses to overwrite an existing project") {
    withTemp { a =>
      Journal.init(a, "demo", "test")
      val exported = Archive.build(a).toOption.get
      assert(Archive.restore(a, exported.json).isLeft)
    }
  }

  test("import refuses to overwrite a project with the legacy directory") {
    withTemp { a =>
      Journal.init(a, "demo", "test", Journal.LegacyDirName)
      val exported = Archive.build(a).toOption.get
      assert(Archive.restore(a, exported.json).isLeft)
    }
  }

  test("import rejects paths that escape the metadata directory") {
    withTemp { a =>
      Journal.init(a, "demo", "test")
      val exported = Archive.build(a).toOption.get
      val evil = replaceField(
        exported.json,
        "files",
        J.arr(J.obj("path" -> J.str("../evil.md"), "content" -> J.str("x")))
      )
      withTemp { b => assert(Archive.restore(b, evil).isLeft) }
    }
  }

  test("import rejects an absolute path") {
    withTemp { a =>
      Journal.init(a, "demo", "test")
      val exported = Archive.build(a).toOption.get
      val evil = replaceField(
        exported.json,
        "files",
        J.arr(J.obj("path" -> J.str("/tmp/evil.md"), "content" -> J.str("x")))
      )
      withTemp { b => assert(Archive.restore(b, evil).isLeft) }
    }
  }

  test("import rejects a file entry that shadows the journal") {
    withTemp { a =>
      Journal.init(a, "demo", "test")
      val exported = Archive.build(a).toOption.get
      val evil = replaceField(
        exported.json,
        "files",
        J.arr(J.obj("path" -> J.str(Journal.FileName), "content" -> J.str("x")))
      )
      withTemp { b => assert(Archive.restore(b, evil).isLeft) }
    }
  }

  test("import rejects a tampered journal") {
    withTemp { a =>
      Journal.init(a, "demo", "test")
      Journal.append(a, "test", "note.add", J.obj("note" -> J.str("n1"), "text" -> J.str("hi")))
      val exported = Archive.build(a).toOption.get
      val lines = exported.json.arrField("journal").get
      val tampered = lines.updated(
        0,
        lines.head match
          case J.Str(line) => J.Str(line.replace("demo", "evil"))
          case other       => other
      )
      val evil = replaceField(exported.json, "journal", J.Arr(tampered))
      withTemp { b => assert(Archive.restore(b, evil).isLeft) }
    }
  }

  test("import rejects an unknown format") {
    withTemp { b =>
      assert(Archive.restore(b, J.obj("format" -> J.str("something-else"), "version" -> J.num(1))).isLeft)
    }
  }
