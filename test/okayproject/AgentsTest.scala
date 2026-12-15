package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

class AgentsTest extends munit.FunSuite:
  private def tempProject(): Path =
    val dir = Files.createTempDirectory("okay-agents")
    assertEquals(Cli.capture(Vector("init", "--root", dir.toString, "--name", "demo"), dir)._1, 0)
    dir

  private def okay(root: Path, args: String*): (Int, String, String) =
    Cli.capture(Vector("--root", root.toString, "--actor", "t") ++ args, root)

  test("hooks merge keeps foreign settings and is idempotent") {
    val foreign = J.parse(
      """{"model":"x","env":{"A":"1"},"hooks":{"Stop":[{"hooks":[{"type":"command","command":"other"}]}]}}"""
    ).toOption.get
    val once = Install.withHooks(foreign, logPrompts = false)
    val twice = Install.withHooks(once, logPrompts = false)
    assertEquals(twice, once)
    val rendered = J.render(once)
    assert(rendered.contains("\"command\":\"other\""))
    assert(rendered.contains(".okay-project/bin/okay hook session-start"))
    assertEquals(once.field("env").flatMap(_.strField("OKAY_ACTOR")), Some("agent:claude"))
    assertEquals(once.field("env").flatMap(_.strField("A")), Some("1"))
    val stops = once.field("hooks").flatMap(_.arrField("Stop")).get
    assertEquals(stops.size, 2)
  }

  test("prompt logging is opt-in and removable") {
    val on = Install.withHooks(J.obj(), logPrompts = true)
    assert(on.field("hooks").flatMap(_.arrField("UserPromptSubmit")).isDefined)
    val off = Install.withHooks(on, logPrompts = false)
    assert(off.field("hooks").flatMap(_.arrField("UserPromptSubmit")).isEmpty)
  }

  test("mcp entry is added next to other servers") {
    val cfg = Install.withMcp(J.parse("""{"mcpServers":{"x":{"command":"y"}}}""").toOption.get)
    val servers = cfg.field("mcpServers").get
    assert(servers.field("x").isDefined)
    assert(J.render(servers.field("okay").get).contains("bin/okay mcp"))
  }

  test("install wires a project and can be rerun") {
    val root = tempProject()
    Files.write(root.resolve("AGENTS.md"), "# Mine\n\nkeep me\n".getBytes(UTF_8))
    val first = okay(root, "install")
    assertEquals(first._1, 0, first._3)
    assertEquals(okay(root, "install")._1, 0)
    assert(Files.isExecutable(root.resolve(Install.Launcher)))
    assert(Files.exists(root.resolve(".claude/skills/okay-project/SKILL.md")))
    assert(Files.exists(root.resolve(".mcp.json")))
    val agents = new String(Files.readAllBytes(root.resolve("AGENTS.md")), UTF_8)
    assert(agents.startsWith("# Mine\n\nkeep me\n"))
    assertEquals(agents.split("okay-project:begin", -1).length, 2)
    val ignore = new String(Files.readAllBytes(root.resolve(".okay-project/.gitignore")), UTF_8)
    assert(ignore.contains("bin/okay-local"))
  }

  test("mcp initialize, list and a validated write") {
    val root = tempProject()
    val init = Mcp.handle("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26"}}""", root).get
    assertEquals(init.field("result").flatMap(_.strField("protocolVersion")), Some("2025-03-26"))
    assertEquals(Mcp.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""", root), None)
    val list = Mcp.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""", root).get
    assert(J.render(list).contains("\"task_claim\""))
    def call(name: String, args: String): J =
      Mcp.handle(s"""{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"$name","arguments":$args}}""", root)
        .get.field("result").get
    assertEquals(call("task_open", """{"title":"--weird title","id":"t1"}""").boolField("isError"), Some(false))
    assertEquals(call("task_claim", """{"id":"t1"}""").boolField("isError"), Some(false))
    assertEquals(call("task_close", """{"id":"nope"}""").boolField("isError"), Some(true))
    assertEquals(call("state_update", """{"patch":{"step":"one"}}""").boolField("isError"), Some(false))
    val st = Journal.loadState(root).toOption.get
    assertEquals(st.tasks("t1").title, "--weird title")
    assert(st.tasks("t1").claim.isDefined)
    assertEquals(st.facts.strField("step"), Some("one"))
  }

  test("session hooks record the session, brief, nudge once and end") {
    val root = tempProject()
    assertEquals(okay(root, "context", "set", "first context")._1, 0)
    val payload = J.parse("""{"session_id":"ABCDEF12-3456","source":"startup"}""").toOption.get
    val hook = Hooks.Hook(root, payload, "agent:claude")
    val brief = hook.sessionStart()
    assert(brief.contains("first context"))
    assert(brief.contains("cc-abcdef12"))
    hook.sessionStart()
    val st = Journal.loadState(root).toOption.get
    assert(st.sessions("cc-abcdef12").active)
    assertEquals(st.docs("cc-abcdef12").kind, "chat")
    assertEquals(hook.stop(), None)
    assertEquals(okay(root, "task", "open", "work")._1, 0)
    val nudge = hook.stop()
    assert(nudge.exists(_.contains("\"decision\":\"block\"")), nudge.toString)
    assertEquals(hook.stop(), None)
    val active = Hooks.Hook(root, J.parse("""{"session_id":"ABCDEF12","stop_hook_active":true}""").toOption.get, "x")
    assertEquals(active.stop(), None)
    assertEquals(okay(root, "context", "set", "second")._1, 0)
    assertEquals(hook.stop(), None)
    hook.sessionEnd()
    assert(!Journal.loadState(root).toOption.get.sessions("cc-abcdef12").active)
  }

  test("commit takes .okay-project only and leaves other staged work alone") {
    val root = Files.createTempDirectory("okay-commit")
    def git(args: String*) = Git.exec(root, (Seq("-c", "user.email=t@t", "-c", "user.name=t") ++ args)*)
    assert(git("init", "-q").ok)
    assertEquals(Cli.capture(Vector("init", "--root", root.toString), root)._1, 0)
    assertEquals(okay(root, "install")._1, 0)
    Files.write(root.resolve("work.txt"), "wip".getBytes(UTF_8))
    assert(git("add", "work.txt").ok)
    assert(git("commit", "-q", "--allow-empty", "-m", "base").ok)
    Files.write(root.resolve("other.txt"), "sibling".getBytes(UTF_8))
    assert(git("add", "other.txt").ok)
    assertEquals(okay(root, "snapshot", "capture")._1, 0)
    val done = okay(root, "commit", "--message", "history")
    assertEquals(done._1, 0, done._3)
    val files = git("show", "--name-only", "--format=", "HEAD").out.split("\n").toSet
    assert(files.contains(".okay-project/journal.jsonl"), files.toString)
    assert(files.contains(".okay-project/snapshot.json"), files.toString)
    assert(!files.contains("other.txt"))
    assert(git("diff", "--cached", "--name-only").out.contains("other.txt"))
    assert(okay(root, "commit")._2.contains("nothing to commit"))
  }

