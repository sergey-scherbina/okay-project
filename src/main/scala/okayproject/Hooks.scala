package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths, StandardOpenOption}

/** Claude Code hook entry points: `okay hook <name>` with the hook's JSON on
  * stdin. A hook never fails the agent: outside a project it does nothing, and
  * every error is reported on stderr with exit code 0.
  */
object Hooks:
  val Agent = "claude"
  private val NudgeEvery = 10
  private val NudgeMark = "okay: asked for a context rewrite"

  def run(p: Cli.Parsed, cwd: Path): Unit =
    val name = p.positional.drop(1).headOption.getOrElse("")
    val payload = J.parse(readStdin()).getOrElse(J.Obj(Vector.empty))
    val dir = payload.strField("cwd").map(Paths.get(_)).getOrElse(cwd)
    Journal.findRoot(dir).foreach { root =>
      try
        val actor = p.value("actor").orElse(Option(System.getenv("OKAY_ACTOR"))).getOrElse(s"agent:$Agent")
        val hook = Hook(root, payload, actor, logPrompts = p.flag("log"))
        name match
          case "session-start" => print(hook.sessionStart())
          case "stop"          => hook.stop().foreach(println)
          case "session-end"   => hook.sessionEnd()
          case "prompt"        => hook.prompt().foreach(print)
          case other           => Console.err.println(s"okay hook: unknown hook '$other'")
      catch case e: Exception => Console.err.println(s"okay hook $name: ${Option(e.getMessage).getOrElse(e.toString)}")
    }

  /** `cc-` and the first 8 characters of the harness session id. */
  def sessionId(payload: J): String =
    val raw = payload.strField("session_id").getOrElse("unknown").filter(_.isLetterOrDigit).toLowerCase
    s"cc-${raw.take(8)}"

  private def readStdin(): String =
    val out = new java.io.ByteArrayOutputStream
    val buffer = new Array[Byte](8192)
    try
      var n = System.in.read(buffer)
      while n >= 0 do
        out.write(buffer, 0, n)
        n = System.in.read(buffer)
    catch case _: java.io.IOException => ()
    out.toString("UTF-8")

  final case class Hook(root: Path, payload: J, actor: String, logPrompts: Boolean = false):
    val sid: String = sessionId(payload)

    private def cli(args: String*): (Int, String, String) =
      Cli.capture(Vector("--root", root.toString, "--actor", actor) ++ args, root)

    private def state(): State = Journal.loadState(root).fold(e => throw new Cli.CliError(e), identity)

    /** Commits the metadata directory unless `OKAY_NO_COMMIT=1`; never fails the hook. */
    def commit(message: String): Unit =
      if !Option(System.getenv("OKAY_NO_COMMIT")).contains("1") then
        Git.commitHistory(root, message).left.foreach(e => Console.err.println(s"okay hook: commit skipped: $e"))

    def sessionStart(): String =
      commit(s"okay: project history before session $sid")
      val before = state()
      if !before.sessions.contains(sid) then cli("session", "start", Agent, "--id", sid)
      if !before.docs.contains(sid) then
        cli("chat", "new", "--id", sid, s"Claude Code session ${Time.nowIso().take(10)} ($sid)")
      exportEnv()
      briefing(state())

    private def exportEnv(): Unit =
      Option(System.getenv("CLAUDE_ENV_FILE")).filter(_.nonEmpty).foreach { file =>
        val lines = s"export OKAY_SESSION=$sid\nexport OKAY_ACTOR=$actor\n"
        Files.write(Paths.get(file), lines.getBytes(UTF_8), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
      }

    def briefing(st: State): String =
      val sb = new StringBuilder
      def line(s: String = ""): Unit = sb.append(s).append('\n')
      line(s"# okay-project: ${st.name}")
      line()
      line(s"This session is `$sid` in the project history; its raw log is chat `$sid`")
      line(s"(`okay chat append $sid \"...\"`). Claim tasks before working on them")
      line("(`okay task claim <id>`), record decisions with `okay note`, and before you")
      line("finish rewrite the context (`okay context set --file <path>`) so it is true")
      val launcher = Install.launcher(root)
      if Files.isRegularFile(root.resolve(launcher)) then
        line(s"at the end of this session. Use `$launcher` if `okay` is not on PATH.")
      else line("at the end of this session.")
      line()
      line("Every task has its own context. Work each task in an `okay-task` subagent")
      line("(prompt: the task id): it starts from `okay task brief <id>` (project context +")
      line("task + task context) and rewrites the task context before it returns; you then")
      line("fold its result into the project context.")
      st.docs.values.find(d => d.kind == "context" && d.status == "open").foreach { d =>
        line()
        line("## Context")
        line()
        line(d.body.trim)
      }
      st.sessions.get(sid).flatMap(_.task).foreach { t =>
        line()
        line(s"## Focus: task `$t`")
        line()
        line(s"This session is focused on task `$t`: keep its task context true")
        line(s"(`okay task context $t set --file <path>`), not the project context;")
        line("`okay focus --clear` ends the focus.")
        st.docs.get(Cli.taskContextId(t)).foreach { d =>
          line()
          line(d.body.trim)
        }
      }
      val sprint = cli("sprint")
      if sprint._1 == 0 then
        line()
        line("## Sprint")
        line()
        line(sprint._2.trim)
      val claimed = st.claimedTasks
      if claimed.nonEmpty then
        line()
        line("## Claimed tasks")
        line()
        val now = Time.nowIso()
        claimed.foreach { t =>
          val c = t.claim.get
          val stale = if c.staleAt(now) then " (STALE)" else ""
          line(s"- ${t.id}: ${c.agent}, heartbeat ${c.heartbeat}$stale${c.next.fold("")(n => s", next: $n")}")
        }
      st.facts match
        case J.Obj(fields) if fields.nonEmpty =>
          line()
          line("## State (`okay state`)")
          line()
          line(J.renderPretty(st.facts))
        case _ => ()
      val bugs = st.docs.values.filter(d => d.kind == "bug" && d.status == "open").toVector.sortBy(_.id)
      if bugs.nonEmpty then
        line()
        line("## Open bugs")
        line()
        bugs.foreach(b => line(s"- ${b.id}: ${b.title}"))
      sb.toString

    /** A JSON decision when the agent should rewrite the context first. */
    def stop(): Option[String] =
      if payload.boolField("stop_hook_active").contains(true) then None
      else
        val journal = Journal.parse(root).fold(e => throw new Cli.CliError(e), identity)
        journal.events.find(e => e.tpe == "session.start" && e.data.strField("session").contains(sid)) match
          case None => None
          case Some(start) =>
            cli("doc", "sync")
            val events = Journal.parse(root).fold(e => throw new Cli.CliError(e), identity).events
            val st = state()
            val focus = st.sessions.get(sid).flatMap(_.task)
            val contextId = focus match
              case Some(t) => Some(Cli.taskContextId(t))
              case None    => st.docs.values.find(d => d.kind == "context" && d.status == "open").map(_.id)
            def isContext(e: Event): Boolean =
              e.tpe == "doc.put" && contextId.exists(id => e.data.strField("doc").contains(id))
            def isOwn(e: Event): Boolean =
              e.tpe.startsWith("session.") || e.data.strField("doc").contains(sid)
            val from = events
              .filter(e => e.tpe == "session.focus" && e.data.strField("session").contains(sid))
              .lastOption.map(_.seq).getOrElse(start.seq)
            val since = events.filter(_.seq > from)
            val lastContext = since.filter(isContext).lastOption.map(_.seq).getOrElse(start.seq)
            val pending = since.filter(e => e.seq > lastContext && !isOwn(e) && !isContext(e))
            val lastNudge = since.filter(e =>
              e.tpe == "doc.append" && e.data.strField("doc").contains(sid) &&
                e.data.strField("text").exists(_.startsWith(NudgeMark))
            ).lastOption.map(_.seq)
            val due = pending.nonEmpty && lastNudge.forall(n => pending.count(_.seq > n) >= NudgeEvery)
            if !due then None
            else
              cli("chat", "append", sid, "--", s"$NudgeMark (${pending.size} events since the last context update)")
              val reason = focus match
                case Some(t) =>
                  s"okay-project: this session is focused on task `$t` and added ${pending.size} event(s) " +
                    "that its task context does not reflect yet. Rewrite the task context so it is true now " +
                    s"(`okay task context $t set --file <path>`: goal, done, next, decisions, open questions, files); " +
                    "leave the project context alone. If nothing changed that the task context should say, just finish."
                case None =>
                  s"okay-project: this session added ${pending.size} event(s) to the project history " +
                    "but the context does not reflect them yet. Rewrite it so it is true now " +
                    "(`okay context set --file <path>`: present tense, about a page, drop what is no longer true), " +
                    s"and append anything worth keeping to chat `$sid`. If nothing changed that the context should say, just finish."
              Some(J.render(J.obj("decision" -> J.str("block"), "reason" -> J.str(reason))))

    def sessionEnd(): Unit =
      if state().sessions.get(sid).exists(_.active) then
        val reason = payload.strField("reason").getOrElse("ended")
        cli("session", "end", sid, "--summary", s"session ended ($reason)")
      cli("snapshot", "capture")
      commit(s"okay: session $sid")

    /** Logs the prompt (with `--log`) and, when the session is focused on a
      * task, reminds the agent which context this conversation changes.
      */
    def prompt(): Option[String] =
      val st = state()
      if logPrompts then
        payload.strField("prompt").filter(_.trim.nonEmpty).foreach { text =>
          if st.docs.get(sid).exists(_.kind == "chat") then
            cli("chat", "append", sid, "--", s"**user** ${Time.nowIso()}\n\n${text.trim}")
        }
      st.sessions.get(sid).flatMap(_.task).map { t =>
        s"okay: this session is focused on task `$t`; keep its task context true " +
          s"(`okay task context $t set --file <path>`), not the project context. `okay focus --clear` ends the focus.\n"
      }
