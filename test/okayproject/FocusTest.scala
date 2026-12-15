package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

class FocusTest extends munit.FunSuite:
  private def okay(root: Path, args: String*): (Int, String, String) =
    Cli.capture(Vector("--root", root.toString, "--actor", "agent:claude") ++ args, root)

  private val payload = J.parse("""{"session_id":"FACE0001","source":"startup"}""").toOption.get
  private val sid = "cc-face0001"

  private def project(): (Path, Hooks.Hook) =
    val dir = Files.createTempDirectory("okay-focus")
    assertEquals(okay(dir, "init", "--name", "demo")._1, 0)
    assertEquals(okay(dir, "context", "set", "Project context.")._1, 0)
    val hook = Hooks.Hook(dir, payload, "agent:claude")
    hook.sessionStart()
    (dir, hook)

  private def state(root: Path): State = Journal.loadState(root).toOption.get

  test("focus on an issue opens its task, claims it and prints the brief") {
    val (root, _) = project()
    okay(root, "doc", "new", "issue", "Fix login", "--id", "fix-login")
    assertEquals(okay(root, "focus", "fix-login")._1, 1)
    val (code, out, err) = okay(root, "focus", "fix-login", "--session", sid)
    assertEquals(code, 0, err)
    assert(out.contains("focused on task fix-login"))
    assert(out.contains("## Task context"))
    assert(out.contains("Project context."))
    val st = state(root)
    assertEquals(st.sessions(sid).task, Some("fix-login"))
    assertEquals(st.tasks("fix-login").claim.map(_.agent), Some("agent:claude"))
    assert(okay(root, "focus", "--session", sid)._2.contains("focused on task fix-login"))
    assertEquals(okay(root, "focus", "--clear", "--session", sid)._1, 0)
    assertEquals(state(root).sessions(sid).task, None)
  }

  test("focus --new creates the task and its context; unknown and closed tasks are refused") {
    val (root, _) = project()
    val (code, out, err) = okay(root, "focus", "--new", "--session", sid, "--", "Try", "a", "parser")
    assertEquals(code, 0, err)
    assert(out.contains("opened task try-a-parser"), out)
    assert(state(root).docs.contains(Cli.taskContextId("try-a-parser")))
    assertEquals(okay(root, "focus", "nope", "--session", sid)._1, 1)
    okay(root, "task", "close", "try-a-parser")
    assertEquals(okay(root, "focus", "try-a-parser", "--session", sid)._1, 1)
  }

  test("while focused, Stop asks for the task context, prompts get a reminder") {
    val (root, hook) = project()
    okay(root, "focus", "--new", "--session", sid, "--", "Work")
    assertEquals(hook.stop(), None)
    okay(root, "note", "a decision")
    val nudge = hook.stop()
    assert(nudge.exists(_.contains("okay task context work set")), nudge.toString)
    assert(!nudge.exists(_.contains("okay context set")))
    okay(root, "note", "another")
    okay(root, "task", "context", "work", "set", "Done: decision.")
    assertEquals(hook.stop(), None)
    assert(hook.prompt().exists(_.contains("focused on task `work`")))
    assert(hook.sessionStart().contains("## Focus: task `work`"))
    okay(root, "focus", "--clear", "--session", sid)
    assertEquals(hook.prompt(), None)
  }

  test("prompts are logged only with --log") {
    val (root, _) = project()
    val withPrompt = J.parse("""{"session_id":"FACE0001","prompt":"hello there"}""").toOption.get
    Hooks.Hook(root, withPrompt, "agent:claude").prompt()
    assert(!state(root).docs(sid).body.contains("hello there"))
    Hooks.Hook(root, withPrompt, "agent:claude", logPrompts = true).prompt()
    assert(state(root).docs(sid).body.contains("hello there"))
  }

  test("install writes /focus and the prompt hook") {
    val (root, _) = project()
    assertEquals(okay(root, "install", "--launcher", "--no-mcp")._1, 0)
    val command = new String(Files.readAllBytes(root.resolve(".claude/commands/focus.md")), UTF_8)
    assert(command.contains("okay focus"))
    val settings = new String(Files.readAllBytes(root.resolve(".claude/settings.json")), UTF_8)
    assert(settings.contains("UserPromptSubmit"))
  }

  test("mcp focus") {
    val (root, _) = project()
    okay(root, "task", "open", "Thing", "--id", "thing")
    val req = J.parse(s"""{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"focus","arguments":{"session":"$sid","id":"thing"}}}""").toOption.get
    val res = Mcp.handle(J.render(req), root).get
    assert(J.render(res).contains("focused on task thing"), J.render(res))
  }
