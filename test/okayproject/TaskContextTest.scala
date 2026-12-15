package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

class TaskContextTest extends munit.FunSuite:
  private def okay(root: Path, args: String*): (Int, String, String) =
    Cli.capture(Vector("--root", root.toString, "--actor", "t") ++ args, root)

  private def project(): Path =
    val dir = Files.createTempDirectory("okay-taskctx")
    assertEquals(okay(dir, "init", "--name", "demo")._1, 0)
    assertEquals(okay(dir, "context", "set", "Shared project context.")._1, 0)
    dir

  private def state(root: Path): State = Journal.loadState(root).toOption.get

  test("every new task, issue and bug gets its own context") {
    val root = project()
    okay(root, "task", "open", "Build it", "--id", "build")
    okay(root, "doc", "new", "issue", "Fix it", "--id", "fix")
    okay(root, "doc", "new", "bug", "Broken", "--id", "broken")
    okay(root, "doc", "new", "spec", "Format", "--id", "format")
    val docs = state(root).docs
    Vector("build", "fix", "broken").foreach { id =>
      val ctx = docs(Cli.taskContextId(id))
      assertEquals(ctx.kind, "task-context")
      assert(ctx.body.contains(s"Task `$id`"))
      assert(Files.exists(Journal.docFile(root, ctx.path)), ctx.path)
    }
    assert(!docs.contains(Cli.taskContextId("format")))
  }

  test("set, show and brief: project context + task + task context") {
    val root = project()
    okay(root, "doc", "new", "issue", "Fix it", "--id", "fix")
    val issue = Journal.docFile(root, state(root).docs("fix").path)
    Files.write(issue, (new String(Files.readAllBytes(issue), UTF_8) + "\nThe acceptance criteria.\n").getBytes(UTF_8))
    okay(root, "doc", "sync")
    assertEquals(okay(root, "task", "context", "fix", "set", "Done: parser. Next: printer.")._1, 0)
    assert(okay(root, "task", "context", "fix")._2.contains("Next: printer."))
    val (code, brief, err) = okay(root, "task", "brief", "fix")
    assertEquals(code, 0, err)
    assert(brief.contains("Shared project context."))
    assert(brief.contains("The acceptance criteria."))
    assert(brief.contains("Done: parser. Next: printer."))
    assert(brief.indexOf("## Project context") < brief.indexOf("## Task context"))
    assertEquals(okay(root, "task", "brief", "nope")._1, 1)
  }

  test("set creates a missing context for an older task") {
    val root = project()
    Journal.append(root, "t", "task.open", J.obj("task" -> J.str("old"), "title" -> J.str("Old")))
    assertEquals(okay(root, "task", "context", "old")._1, 1)
    assertEquals(okay(root, "task", "context", "old", "set", "Resumed.")._1, 0)
    assertEquals(state(root).docs(Cli.taskContextId("old")).body, "Resumed.")
  }

  test("claiming an issue opens its task; closing the issue closes task and context") {
    val root = project()
    okay(root, "doc", "new", "issue", "Fix it", "--id", "fix")
    val (code, out, err) = okay(root, "task", "claim", "fix", "--agent", "a1")
    assertEquals(code, 0, err)
    assert(out.contains("opened task fix"))
    assertEquals(state(root).tasks("fix").claim.map(_.agent), Some("a1"))
    assertEquals(okay(root, "doc", "close", "fix", "--outcome", "done")._1, 0)
    val s = state(root)
    assertEquals(s.tasks("fix").status, "closed")
    assertEquals(s.docs(Cli.taskContextId("fix")).status, "closed")
  }

  test("a context file written by hand is imported under the task's context id") {
    val root = project()
    val file = Journal.dir(root).resolve("contexts/manual.md")
    Files.createDirectories(file.getParent)
    Files.write(file, "# Context: Manual\n\nBy hand.\n".getBytes(UTF_8))
    okay(root, "doc", "sync")
    assertEquals(state(root).docs(Cli.taskContextId("manual")).kind, "task-context")
  }

  test("install writes the okay-task subagent") {
    val root = project()
    assertEquals(okay(root, "install", "--launcher", "--no-hooks", "--no-mcp")._1, 0)
    val agent = new String(Files.readAllBytes(root.resolve(".claude/agents/okay-task.md")), UTF_8)
    assert(agent.startsWith("---\nname: okay-task\n"))
    assert(new String(Files.readAllBytes(root.resolve("AGENTS.md")), UTF_8).contains("okay-task"))
  }
