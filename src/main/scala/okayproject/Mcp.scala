package okayproject

import java.nio.file.Path

/** `okay mcp`: the CLI as MCP tools over stdio (newline-delimited JSON-RPC).
  *
  * Each tool call is translated into CLI arguments and run through `Cli`, so
  * MCP writes are exactly the validated appends of the command line.
  */
object Mcp:
  val ProtocolVersion = "2025-06-18"

  final case class Param(name: String, tpe: String, description: String, required: Boolean = false)

  final case class Tool(name: String, description: String, params: Vector[Param])(val args: J => Vector[String])

  private def s(j: J, key: String): Option[String] = j.field(key) match
    case Some(J.Str(v)) => Some(v)
    case Some(J.Num(v)) => Some(v)
    case _              => None

  private def opt(j: J, key: String, flag: String): Vector[String] =
    s(j, key).toVector.flatMap(v => Vector(s"--$flag", v))

  private def need(j: J, key: String): String =
    s(j, key).getOrElse(throw new Cli.CliError(s"missing argument '$key'"))

  private def bool(j: J, key: String, flag: String): Vector[String] =
    if j.boolField(key).contains(true) then Vector(s"--$flag") else Vector.empty

  private def str(name: String, description: String, required: Boolean = false) = Param(name, "string", description, required)

  val tools: Vector[Tool] = Vector(
    Tool("status", "Current project state derived from the history: repos, worktrees, tasks, sessions, docs, facts.", Vector())(_ => Vector("status")),
    Tool("context_get", "The compact canonical context: read this first.", Vector())(_ => Vector("context", "show")),
    Tool("context_set", "Rewrite the whole context (end of a session): present tense, about a page.", Vector(str("text", "the new context in markdown", true)))(j =>
      Vector("context", "set", "--", need(j, "text"))),
    Tool("log", "Recent history events.", Vector(Param("limit", "integer", "how many (default 20)"), str("type", "event type prefix, e.g. task.")))(j =>
      Vector("log") ++ opt(j, "limit", "limit") ++ opt(j, "type", "type")),
    Tool("doctor", "Verify the history and recorded paths.", Vector())(_ => Vector("doctor")),
    Tool("state_get", "Read the project fact store (one JSON object), or one key of it.", Vector(str("key", "top-level key")))(j =>
      Vector("state", "get", "--json") ++ s(j, "key").toVector),
    Tool("state_update", "Merge an RFC 7396 JSON merge patch into the fact store (null deletes a key).", Vector(Param("patch", "object", "the merge patch", true)))(j =>
      Vector("state", "update", "--", J.render(j.field("patch").getOrElse(throw new Cli.CliError("missing argument 'patch'"))))),
    Tool("state_reset", "Clear the fact store; only for a genuinely new task.", Vector())(_ => Vector("state", "reset")),
    Tool("task_list", "All tasks with status and claims.", Vector())(_ => Vector("task", "list")),
    Tool("task_open", "Open a task.", Vector(str("title", "what", true), str("id", "stable id"), str("worktree", "worktree id"), str("parent", "parent task id")))(j =>
      Vector("task", "open") ++ opt(j, "id", "id") ++ opt(j, "worktree", "worktree") ++ opt(j, "parent", "parent") ++ Vector("--", need(j, "title"))),
    Tool("task_close", "Close a task with its outcome (releases the claim).", Vector(str("id", "task id", true), str("outcome", "result")))(j =>
      Vector("task", "close", need(j, "id")) ++ opt(j, "outcome", "outcome")),
    Tool("task_claim", "Claim a task before working on it; refused if another agent holds a live claim.", Vector(str("id", "task id", true), str("next", "first step"), Param("force", "boolean", "take over a live claim")))(j =>
      Vector("task", "claim", need(j, "id")) ++ opt(j, "next", "next") ++ bool(j, "force", "force")),
    Tool("task_heartbeat", "Keep a claim alive (stale after 45 minutes) and record progress.", Vector(str("id", "task id", true), str("progress", "done so far"), str("next", "next step")))(j =>
      Vector("task", "heartbeat", need(j, "id")) ++ opt(j, "progress", "progress") ++ opt(j, "next", "next")),
    Tool("task_brief", "Project context + the task + the task's own context: what an agent working on this task starts from.", Vector(str("id", "task, issue or bug id", true)))(j =>
      Vector("task", "brief", need(j, "id"))),
    Tool("task_context_get", "The task's own context (where the last agent on it stopped).", Vector(str("id", "task id", true)))(j =>
      Vector("task", "context", need(j, "id"), "show")),
    Tool("task_context_set", "Rewrite the task's context: goal, done, next, decisions, open questions, files.", Vector(str("id", "task id", true), str("text", "the whole new context (markdown)", true)))(j =>
      Vector("task", "context", need(j, "id"), "set", "--", need(j, "text"))),
    Tool("focus", "Focus a session on one task: from then on the conversation keeps the task context true, not the project context. No id: show the focus.", Vector(str("session", "session id (OKAY_SESSION)", true), str("id", "task, issue or bug id"), str("new", "title of a new task to create and focus"), Param("clear", "boolean", "end the focus")))(j =>
      Vector("focus", "--session", need(j, "session")) ++ bool(j, "clear", "clear") ++
        (s(j, "new") match
          case Some(t) => Vector("--new", "--", t)
          case None    => s(j, "id").toVector)),
    Tool("task_release", "Release a claim.", Vector(str("id", "task id", true), str("reason", "why")))(j =>
      Vector("task", "release", need(j, "id")) ++ opt(j, "reason", "reason")),
    Tool("note", "Record a decision (not chatter).", Vector(str("text", "the decision", true), Param("tags", "array", "tags")))(j =>
      val tags = j.arrField("tags").getOrElse(Vector.empty).collect { case J.Str(t) => Vector("--tag", t) }.flatten
      Vector("note") ++ tags ++ Vector("--", need(j, "text"))),
    Tool("doc_list", "List documents (issue, bug, spec, backlog, sprint, context, chat).", Vector(str("kind", "document kind"), str("status", "open|closed|archived")))(j =>
      Vector("doc", "list") ++ opt(j, "kind", "kind") ++ opt(j, "status", "status")),
    Tool("doc_show", "Show a document.", Vector(str("id", "document id", true)))(j => Vector("doc", "show", need(j, "id"))),
    Tool("doc_new", "Create a document; kind is issue, bug, spec, backlog or sprint.", Vector(str("kind", "document kind", true), str("title", "title", true), str("id", "stable id")))(j =>
      Vector("doc", "new", need(j, "kind")) ++ opt(j, "id", "id") ++ Vector("--", need(j, "title"))),
    Tool("doc_close", "Close a document (checks it off in backlog and sprint).", Vector(str("id", "document id", true), str("outcome", "result")))(j =>
      Vector("doc", "close", need(j, "id")) ++ opt(j, "outcome", "outcome")),
    Tool("doc_sync", "Import edits made to the markdown files into the history.", Vector())(_ => Vector("doc", "sync")),
    Tool("backlog", "The active backlog checklist.", Vector())(_ => Vector("backlog")),
    Tool("sprint", "The active sprint checklist.", Vector())(_ => Vector("sprint")),
    Tool("chat_append", "Append to a raw session log.", Vector(str("id", "chat (session) id", true), str("text", "what happened", true)))(j =>
      Vector("chat", "append", need(j, "id"), "--", need(j, "text")))
  )

  def toolJson(t: Tool): J =
    J.obj(
      "name" -> J.str(t.name),
      "description" -> J.str(t.description),
      "inputSchema" -> J.obj(
        "type" -> J.str("object"),
        "properties" -> J.Obj(t.params.map(p => p.name -> J.obj("type" -> J.str(p.tpe), "description" -> J.str(p.description)))),
        "required" -> J.Arr(t.params.filter(_.required).map(p => J.str(p.name)))
      )
    )

  def serve(cwd: Path): Unit =
    val out = new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8")
    var line = scala.io.StdIn.readLine()
    while line != null do
      if line.trim.nonEmpty then handle(line, cwd).foreach { reply =>
        out.println(J.render(reply))
        out.flush()
      }
      line = scala.io.StdIn.readLine()

  /** One JSON-RPC message in, at most one reply out. */
  def handle(raw: String, cwd: Path): Option[J] =
    J.parse(raw) match
      case Left(e) => Some(error(J.Null, -32700, s"parse error: $e"))
      case Right(msg) =>
        val id = msg.field("id")
        val params = msg.field("params").getOrElse(J.Obj(Vector.empty))
        def ok(result: J): Option[J] = id.map(i => J.obj("jsonrpc" -> J.str("2.0"), "id" -> i, "result" -> result))
        msg.strField("method") match
          case Some("initialize") =>
            ok(
              J.obj(
                "protocolVersion" -> J.str(params.strField("protocolVersion").getOrElse(ProtocolVersion)),
                "capabilities" -> J.obj("tools" -> J.obj()),
                "serverInfo" -> J.obj("name" -> J.str("okay"), "version" -> J.str(Cli.Version)),
                "instructions" -> J.str(
                  "okay-project: this project's plan, context and history. Read context_get first; claim tasks before working; " +
                    "record decisions with note; rewrite the context with context_set at the end of a session."
                )
              )
            )
          case Some("ping")       => ok(J.obj())
          case Some("tools/list") => ok(J.obj("tools" -> J.Arr(tools.map(toolJson))))
          case Some("tools/call") => ok(call(params, cwd))
          case Some(m) if m.startsWith("notifications/") => None
          case Some(m) => id.map(i => error(i, -32601, s"method not found: $m"))
          case None    => id.map(i => error(i, -32600, "invalid request"))

  private def call(params: J, cwd: Path): J =
    val name = params.strField("name").getOrElse("")
    val args = params.field("arguments").getOrElse(J.Obj(Vector.empty))
    def result(text: String, isError: Boolean): J =
      J.obj("content" -> J.arr(J.obj("type" -> J.str("text"), "text" -> J.str(text))), "isError" -> J.bool(isError))
    tools.find(_.name == name) match
      case None => result(s"unknown tool '$name'", true)
      case Some(tool) =>
        try
          val actor = Option(System.getenv("OKAY_ACTOR")).getOrElse("agent:mcp")
          val (code, out, err) = Cli.capture(Vector("--actor", actor) ++ tool.args(args), cwd)
          val text = Vector(out.trim, err.trim).filter(_.nonEmpty).mkString("\n")
          result(if text.isEmpty then "ok" else text, code != 0)
        catch case e: Cli.CliError => result(e.getMessage, true)

  private def error(id: J, code: Int, message: String): J =
    J.obj("jsonrpc" -> J.str("2.0"), "id" -> id, "error" -> J.obj("code" -> J.num(code.toLong), "message" -> J.str(message)))
