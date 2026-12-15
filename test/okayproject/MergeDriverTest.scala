package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

class MergeDriverTest extends munit.FunSuite:
  private def okay(root: Path, args: String*): (Int, String, String) =
    Cli.capture(Vector("--root", root.toString, "--actor", "t") ++ args, root)

  private def project(): Path =
    val dir = Files.createTempDirectory("okay-merge")
    assertEquals(okay(dir, "init", "--name", "demo")._1, 0)
    dir

  private def gitProject(): Path =
    val dir = project()
    Git.exec(dir, "init", "-q")
    Git.exec(dir, "config", "user.email", "t@example.com")
    Git.exec(dir, "config", "user.name", "t")
    dir

  private def fork(root: Path): Path =
    val copy = Files.createTempFile("okay-fork", ".jsonl")
    Files.copy(Journal.file(root), copy, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    copy

  private def read(path: Path): String = new String(Files.readAllBytes(path), UTF_8)

  test("the journal driver merges both sides' events into ours") {
    val root = project()
    val theirs = fork(root)
    okay(root, "note", "ours")
    val other = project()
    Files.copy(theirs, Journal.file(other), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    okay(other, "task", "open", "Theirs", "--id", "t1")
    val ours = fork(root)
    val (code, _, err) = okay(root, "merge-driver", "journal", "/dev/null", ours.toString, Journal.file(other).toString)
    assertEquals(code, 0, err)
    val events = Journal.parseJournalFile(ours).toOption.get
    assertEquals(events.map(_.tpe).filter(t => t == "note.add" || t == "task.open").sorted, Vector("note.add", "task.open"))
    assert(Fold.fold(events).isRight)
  }

  test("the journal driver refuses histories that do not fold together") {
    val root = project()
    val base = fork(root)
    val other = project()
    Files.copy(base, Journal.file(other), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    okay(root, "task", "open", "A", "--id", "t1")
    okay(other, "task", "open", "B", "--id", "t1")
    val ours = fork(root)
    val before = read(ours)
    val (code, _, _) = okay(root, "merge-driver", "journal", "/dev/null", ours.toString, Journal.file(other).toString)
    assertEquals(code, 1)
    assertEquals(read(ours), before)
  }

  test("a view kept by a merge is rendered by doc sync, not imported") {
    val root = gitProject()
    assertEquals(okay(root, "doc", "new", "issue", "Thing", "--id", "thing")._1, 0)
    val file = Journal.docFile(root, Journal.dirName(root) + "/issues/thing.md")
    val old = read(file)
    Files.write(file, (old + "\nnewer text\n").getBytes(UTF_8))
    assertEquals(okay(root, "doc", "sync")._1, 0)
    val current = read(file)
    assert(current != old)
    Files.write(file, old.getBytes(UTF_8))
    val relative = root.toRealPath().relativize(file.toRealPath()).toString
    assertEquals(okay(root, "merge-driver", "view", "/dev/null", file.toString, file.toString, relative)._1, 0)
    val events = Journal.parse(root).toOption.get.events.length
    val (check, out, _) = okay(root, "doc", "sync", "--check")
    assertEquals(check, 1)
    assert(out.contains("stale"), out)
    assertEquals(okay(root, "doc", "sync")._1, 0)
    assertEquals(Journal.parse(root).toOption.get.events.length, events)
    assertEquals(read(file), current)
    assert(Git.staleViews(root).isEmpty)
    Files.write(file, old.getBytes(UTF_8))
    assertEquals(okay(root, "doc", "sync")._1, 0)
    assertEquals(Journal.parse(root).toOption.get.events.length, events + 1)
  }

  test("install names the drivers in .gitattributes and defines them in git config") {
    val root = gitProject()
    assertEquals(okay(root, "install", "--launcher", "--no-hooks", "--no-mcp")._1, 0)
    assertEquals(okay(root, "install", "--launcher", "--no-hooks", "--no-mcp")._1, 0)
    val attributes = read(Journal.dir(root).resolve(".gitattributes"))
    assertEquals(attributes, Install.gitAttributes.mkString("", "\n", "\n"))
    val driver = Git.exec(root, "config", "--get", "merge.okay-journal.driver")
    assert(driver.ok && driver.out.endsWith("bin/okay merge-driver journal %O %A %B %P"), driver.out)
    assert(Git.exec(root, "config", "--get", "merge.okay-view.driver").out.contains("merge-driver view"))
  }
