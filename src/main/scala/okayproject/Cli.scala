package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import scala.collection.mutable
import scala.jdk.CollectionConverters.*

/** Command line surface. The CLI is the only writer of the journal; agents and
  * humans use it instead of editing history by hand.
  */
object Cli:
  val Version = "0.15.0"

  final class CliError(message: String) extends Exception(message)

  /** Ends the command with a non-zero exit code after it has printed its report. */
  private final class ExitCode(val code: Int) extends Exception

  final case class Parsed(
      positional: Vector[String],
      values: Map[String, Vector[String]],
      flags: Set[String]
  ):
    def value(name: String): Option[String] = values.get(name).flatMap(_.lastOption)
    def all(name: String): Vector[String] = values.getOrElse(name, Vector.empty)
    def flag(name: String): Boolean = flags.contains(name)

  private val valuedOptions = Set(
    "root",
    "actor",
    "name",
    "kind",
    "url",
    "default-branch",
    "id",
    "path",
    "purpose",
    "base",
    "worktree",
    "parent",
    "outcome",
    "task",
    "summary",
    "tag",
    "scope",
    "limit",
    "type",
    "status",
    "at",
    "note",
    "file",
    "from",
    "to",
    "interval",
    "agent",
    "progress",
    "next",
    "reason",
    "bin",
    "event",
    "message",
    "session"
  )

  def parseArgs(args: Vector[String]): Either[String, Parsed] =
    val positional = Vector.newBuilder[String]
    val values = mutable.Map.empty[String, Vector[String]]
    val flags = mutable.Set.empty[String]
    var error: Option[String] = None
    var i = 0
    while i < args.length && error.isEmpty do
      val arg = args(i)
      if arg == "--" then
        positional ++= args.drop(i + 1)
        i = args.length
      else if arg.startsWith("--") && arg.length > 2 then
        val body = arg.drop(2)
        val eq = body.indexOf('=')
        val key = if eq < 0 then body else body.take(eq)
        val inline = if eq < 0 then None else Some(body.drop(eq + 1))
        inline match
          case Some(value) => values(key) = values.getOrElse(key, Vector.empty) :+ value
          case None =>
            if valuedOptions(key) then
              if i + 1 >= args.length then error = Some(s"option --$key needs a value")
              else
                values(key) = values.getOrElse(key, Vector.empty) :+ args(i + 1)
                i += 1
            else flags += key
      else positional += arg
      i += 1
    error.toLeft(Parsed(positional.result(), values.toMap, flags.toSet))

  def run(args: Vector[String], cwd: Path): Int =
    parseArgs(args) match
      case Left(message) =>
        Console.err.println(s"okay: $message")
        1
      case Right(parsed) =>
        try
          dispatch(parsed, cwd)
          0
        catch
          case e: ExitCode => e.code
          case e: CliError =>
            Console.err.println(s"okay: ${e.getMessage}")
            1
          case e: Exception =>
            Console.err.println(s"okay: unexpected error: ${Option(e.getMessage).getOrElse(e.toString)}")
            1

  /** Runs a command with its stdout and stderr captured: (exit code, out, err). */
  def capture(args: Vector[String], cwd: Path): (Int, String, String) =
    val out = new java.io.ByteArrayOutputStream
    val err = new java.io.ByteArrayOutputStream
    val code = Console.withOut(new java.io.PrintStream(out, true, "UTF-8")) {
      Console.withErr(new java.io.PrintStream(err, true, "UTF-8")) {
        run(args, cwd)
      }
    }
    (code, out.toString("UTF-8"), err.toString("UTF-8"))

  private def dispatch(p: Parsed, cwd: Path): Unit =
    p.positional.headOption match
      case Some("init")     => cmdInit(p, cwd)
      case Some("status")   => cmdStatus(p, cwd)
      case Some("log")      => cmdLog(p, cwd)
      case Some("doctor")   => cmdDoctor(p, cwd)
      case Some("note")     => cmdNote(p, cwd)
      case Some("rename")   => cmdRename(p, cwd)
      case Some("version")  => println(s"okay-project $Version")
      case Some("help")     => println(usageText)
      case None             => println(usageText)
      case Some("repo") =>
        p.positional.drop(1).headOption match
          case Some("add")    => cmdRepoAdd(p, cwd)
          case Some("list")   => cmdRepoList(p, cwd)
          case Some("remove") => cmdRepoRemove(p, cwd)
          case _              => throw new CliError("usage: okay repo add|list|remove ...")
      case Some("worktree") =>
        p.positional.drop(1).headOption match
          case Some("add")      => cmdWorktreeAdd(p, cwd)
          case Some("list")     => cmdWorktreeList(p, cwd)
          case Some("remove")   => cmdWorktreeRemove(p, cwd)
          case Some("retarget") => cmdWorktreeRetarget(p, cwd)
          case _              => throw new CliError("usage: okay worktree add|list|remove ...")
      case Some("task") =>
        p.positional.drop(1).headOption match
          case Some("open")  => cmdTaskOpen(p, cwd)
          case Some("close") => cmdTaskClose(p, cwd)
          case Some("list")  => cmdTaskList(p, cwd)
          case Some("claim")     => cmdTaskClaim(p, cwd)
          case Some("heartbeat") => cmdTaskHeartbeat(p, cwd)
          case Some("release")   => cmdTaskRelease(p, cwd)
          case Some("brief")     => cmdTaskBrief(p, cwd)
          case Some("context")   => cmdTaskContext(p, cwd)
          case _             => throw new CliError("usage: okay task open|close|list|claim|heartbeat|release|brief|context ...")
      case Some("session") =>
        p.positional.drop(1).headOption match
          case Some("start") => cmdSessionStart(p, cwd)
          case Some("end")   => cmdSessionEnd(p, cwd)
          case _             => throw new CliError("usage: okay session start|end ...")
      case Some("doc") =>
        p.positional.drop(1).headOption match
          case Some("new")     => cmdDocNew(p, cwd)
          case Some("list")    => cmdDocList(p, cwd)
          case Some("show")    => cmdDocShow(p, cwd)
          case Some("history") => cmdDocHistory(p, cwd)
          case Some("diff")    => cmdDocDiff(p, cwd)
          case Some("sync")    => cmdDocSync(p, cwd)
          case Some("render")  => cmdDocRender(p, cwd)
          case Some("close")   => cmdDocClose(p, cwd)
          case Some("reopen")  => cmdDocReopen(p, cwd)
          case Some("archive") => cmdDocArchive(p, cwd)
          case _               => throw new CliError("usage: okay doc new|list|show|history|diff|sync|render|close|reopen|archive ...")
      case Some("backlog") => cmdList(p, cwd, "backlog")
      case Some("sprint")  => cmdList(p, cwd, "sprint")
      case Some("context") => cmdContext(p, cwd)
      case Some("chat")    => cmdChat(p, cwd)
      case Some("snapshot") => cmdSnapshot(p, cwd)
      case Some("schema")   => cmdSchema(p, cwd)
      case Some("history")  => cmdHistory(p, cwd)
      case Some("watch")    => cmdWatch(p, cwd)
      case Some("export")   => cmdExport(p, cwd)
      case Some("import")   => cmdImport(p, cwd)
      case Some("state")    => cmdState(p, cwd)
      case Some("install")  => Install.run(p, cwd)
      case Some("hook")     => Hooks.run(p, cwd)
      case Some("mcp")      => Mcp.serve(cwd)
      case Some("commit")   => cmdCommit(p, cwd)
      case Some("focus")    => cmdFocus(p, cwd)
      case Some("merge-driver") => cmdMergeDriver(p, cwd)
      case Some(other) => throw new CliError(s"unknown command '$other' (try 'okay help')")

  // ---------------------------------------------------------------- commands

  private def cmdInit(p: Parsed, cwd: Path): Unit =
    val root = p.value("root").map(r => cwd.resolve(r).toAbsolutePath.normalize).getOrElse(cwd)
    val name = p
      .value("name")
      .getOrElse(Option(root.getFileName).map(_.toString).filter(_.nonEmpty).getOrElse("project"))
    val dirName = if p.flag("legacy-dir") then Journal.LegacyDirName else Journal.DirName
    val event = orFail(Journal.init(root, name, actor(p), dirName))
    println(s"initialized $root")
    println(s"  project  $name")
    println(s"  journal  ${Util.relPath(root, Journal.file(root))}")
    println(s"  ${event.id}  ${event.tpe}")

  private def cmdStatus(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val journal = loadJournal(root)
    val state = foldState(journal.events)
    if p.flag("json") then
      println(J.render(Codec.stateToJson(state, Some(liveState(root, state)))))
    else printStatus(root, journal, state)

  private def cmdLog(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val journal = loadJournal(root)
    val limit = p.value("limit").flatMap(_.toIntOption).getOrElse(20)
    val prefix = p.value("type")
    val selected = journal.events.filter(e => prefix.forall(pt => e.tpe.startsWith(pt))).takeRight(limit)
    if p.flag("json") then selected.foreach(e => println(J.render(Codec.eventToJson(e))))
    else if selected.isEmpty then println("no events")
    else
      selected.foreach { e =>
        println(s"${pad(e.id, 10)} ${pad(e.ts, 20)} ${pad(e.actor, 16)} ${pad(e.tpe, 20)} ${J.render(e.data)}")
      }

  private def cmdDoctor(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val problems = Vector.newBuilder[String]
    val warnings = Vector.newBuilder[String]
    Journal.parse(root) match
      case Left(message) => problems += s"journal: $message"
      case Right(journal) =>
        Fold.fold(journal.events) match
          case Left(error) => problems += s"fold: ${error.render}"
          case Right(state) =>
            if Files.exists(Snapshot.file(root)) then
              Snapshot.read(root, journal) match
                case None =>
                  warnings += "snapshot: invalid or stale cache, ignored (rebuild with 'okay snapshot capture')"
                case Some(base) =>
                  Fold.foldFrom(base, journal.events.dropWhile(_.seq <= base.lastSeq)) match
                    case Left(error) => warnings += s"snapshot: cannot replay from cache: ${error.render}"
                    case Right(fromCache) =>
                      if fromCache != state then warnings += "snapshot: cache disagrees with the full fold"
            state.repos.values.toVector.sortBy(_.id).foreach { repo =>
              val path = Util.storedPath(root, repo.path)
              if !Files.isDirectory(path) then problems += s"repo '${repo.id}': path missing: $path"
            }
            state.worktrees.values.toVector.sortBy(_.id).foreach { worktree =>
              val path = Util.storedPath(root, worktree.path)
              val status = Git.treeStatus(path)
              if !status.exists then problems += s"worktree '${worktree.id}': path missing: $path"
              else if !status.isGit then problems += s"worktree '${worktree.id}': not a git tree: $path"
            }
    val found = problems.result()
    val noted = warnings.result()
    if p.flag("json") then
      println(
        J.render(
          J.obj(
            "ok" -> J.bool(found.isEmpty),
            "problems" -> J.Arr(found.map(J.str)),
            "warnings" -> J.Arr(noted.map(J.str))
          )
        )
      )
    else
      if found.isEmpty then println("ok  history is valid, every recorded path exists")
      else found.foreach(problem => println(s"problem  $problem"))
      noted.foreach(warning => println(s"warning  $warning"))
    if found.nonEmpty then throw new ExitCode(1)

  private def cmdRepoAdd(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "repo id")
    val pathArg = req(p.positional.drop(2).drop(1).headOption, "repo path")
    val path = cwd.resolve(pathArg).toAbsolutePath.normalize
    if !Files.isDirectory(path) then throw new CliError(s"not a directory: $path")
    val kind = p.value("kind").getOrElse("git")
    if kind == "git" && !Git.exec(path, "rev-parse", "--git-dir").ok then
      throw new CliError(s"not a git repository (use --kind dir to record it anyway): $path")
    val data = J.Obj(
      Vector("repo" -> J.str(id), "path" -> J.str(Util.relPath(root, path)), "kind" -> J.str(kind)) ++
        p.value("url").map(u => "url" -> J.str(u)) ++
        p.value("default-branch").map(b => "defaultBranch" -> J.str(b))
    )
    val event = checkedAppend(root, p, "repo.add", data)
    println(s"added repo $id  ${Util.relPath(root, path)}  (${event.id})")

  private def cmdRepoList(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val repos = state.repos.values.toVector.sortBy(_.id)
    if p.flag("json") then println(J.render(J.Arr(repos.map(Codec.repoToJson))))
    else if repos.isEmpty then println("no repos")
    else
      repos.foreach { repo =>
        println(s"${pad(repo.id, 20)} ${pad(repo.kind, 5)} ${pad(repo.defaultBranch.getOrElse("-"), 12)} ${Util.storedPath(root, repo.path)}")
      }

  private def cmdRepoRemove(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "repo id")
    val event = checkedAppend(root, p, "repo.remove", J.obj("repo" -> J.str(id)))
    println(s"removed repo $id  (${event.id})")

  private def cmdWorktreeAdd(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val repoId = req(p.positional.drop(2).headOption, "repo")
    val branch = req(p.positional.drop(2).drop(1).headOption, "branch")
    val repo = state.repos.getOrElse(repoId, throw new CliError(s"unknown repo '$repoId'"))
    val repoDir = Util.storedPath(root, repo.path)
    val id = p.value("id").getOrElse(Util.unique(Util.slug(s"$repoId-$branch"), state.worktrees.keySet))
    val path = p.value("path") match
      case Some(raw) => cwd.resolve(raw).toAbsolutePath.normalize
      case None =>
        val base = Option(repoDir.getParent).getOrElse(repoDir)
        base.resolve(".okay-worktrees").resolve(repoId).resolve(id)
    if p.flag("git") then
      val result = Git.worktreeAdd(repoDir, path, branch, p.value("base"))
      if !result.ok then throw new CliError(s"git worktree add failed: ${result.out}")
    val data = J.Obj(
      Vector(
        "worktree" -> J.str(id),
        "repo" -> J.str(repoId),
        "path" -> J.str(Util.relPath(root, path)),
        "branch" -> J.str(branch)
      ) ++ p.value("purpose").map(x => "purpose" -> J.str(x))
    )
    try
      val event = checkedAppend(root, p, "worktree.add", data)
      println(s"added worktree $id  $branch  ${Util.relPath(root, path)}  (${event.id})")
    catch
      case e: CliError if p.flag("git") =>
        Git.worktreeRemove(repoDir, path, force = true)
        throw e

  private def cmdWorktreeList(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val worktrees = state.worktrees.values.toVector.sortBy(_.id)
    if p.flag("json") then
      val live = J.Obj(worktrees.map(w => w.id -> treeJson(Git.treeStatus(Util.storedPath(root, w.path)))))
      println(J.render(J.obj("worktrees" -> J.Arr(worktrees.map(Codec.worktreeToJson)), "live" -> live)))
    else if worktrees.isEmpty then println("no worktrees")
    else
      worktrees.foreach { worktree =>
        val status = Git.treeStatus(Util.storedPath(root, worktree.path))
        val health =
          if !status.exists then "missing"
          else if !status.isGit then "not git"
          else if status.dirty > 0 then s"${status.dirty} changed"
          else "clean"
        println(s"${pad(worktree.id, 24)} ${pad(worktree.repo, 12)} ${pad(worktree.branch, 18)} ${pad(health, 12)} ${Util.storedPath(root, worktree.path)}")
      }

  private def cmdWorktreeRemove(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val id = req(p.positional.drop(2).headOption, "worktree id")
    val worktree = state.worktrees.getOrElse(id, throw new CliError(s"unknown worktree '$id'"))
    val repo = state.repos.getOrElse(worktree.repo, throw new CliError(s"worktree '$id' points to unknown repo '${worktree.repo}'"))
    if p.flag("git") then
      val result = Git.worktreeRemove(Util.storedPath(root, repo.path), Util.storedPath(root, worktree.path), p.flag("force"))
      if !result.ok then throw new CliError(s"git worktree remove failed: ${result.out}")
    val event = checkedAppend(root, p, "worktree.remove", J.obj("worktree" -> J.str(id)))
    println(s"removed worktree $id  (${event.id})")

  private def cmdTaskOpen(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val title = p.positional.drop(2).mkString(" ").trim
    if title.isEmpty then throw new CliError("usage: okay task open <title...>")
    val id = p.value("id").getOrElse(Util.unique(Util.slug(title), state.tasks.keySet))
    val data = J.Obj(
      Vector("task" -> J.str(id), "title" -> J.str(title)) ++
        p.value("worktree").map(w => "worktree" -> J.str(w)) ++
        p.value("parent").map(t => "parent" -> J.str(t))
    )
    val event = checkedAppend(root, p, "task.open", data)
    println(s"opened task $id  $title  (${event.id})")
    ensureTaskContext(root, p, id, title)

  private def cmdTaskClose(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "task id")
    val data = J.Obj(
      Vector("task" -> J.str(id)) ++ p.value("outcome").map(o => "outcome" -> J.str(o))
    )
    val event = checkedAppend(root, p, "task.close", data)
    println(s"closed task $id  (${event.id})")
    closeTaskContext(root, p, id)

  private def cmdTaskList(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val tasks = state.tasks.values.toVector.sortBy(t => (t.status != "open", t.id))
    if p.flag("json") then println(J.render(J.Arr(tasks.map(Codec.taskToJson))))
    else if tasks.isEmpty then println("no tasks")
    else
      tasks.foreach { task =>
        val extra = task.worktree.fold("")(w => s"  [$w]") + task.outcome.fold("")(o => s"  -> $o") +
          task.claim.fold("")(c => s"  ${claimLabel(c)}")
        println(s"${pad(task.id, 24)} ${pad(task.status, 7)} ${task.title}$extra")
      }

  private def claimLabel(c: Claim): String =
    val stale = if c.staleAt(Time.nowIso()) then "  STALE" else ""
    s"claimed by ${c.agent}, heartbeat ${c.heartbeat}$stale" + c.next.fold("")(n => s", next: $n")

  private def cmdTaskClaim(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "task id")
    taskFor(root, p, id)
    val agent = p.value("agent").getOrElse(actor(p))
    val data = J.Obj(
      Vector("task" -> J.str(id), "agent" -> J.str(agent)) ++
        (if p.flag("force") then Vector("force" -> J.bool(true)) else Vector.empty) ++
        p.value("next").map(n => "next" -> J.str(n))
    )
    val event = checkedAppend(root, p, "task.claim", data)
    println(s"claimed task $id for $agent  (${event.id})")

  private def cmdTaskHeartbeat(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "task id")
    val data = J.Obj(
      Vector("task" -> J.str(id), "agent" -> J.str(p.value("agent").getOrElse(actor(p)))) ++
        p.value("progress").map(x => "progress" -> J.str(x)) ++
        p.value("next").map(x => "next" -> J.str(x))
    )
    val event = checkedAppend(root, p, "task.heartbeat", data)
    println(s"heartbeat task $id  (${event.id})")

  private def cmdTaskRelease(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "task id")
    val data = J.Obj(Vector("task" -> J.str(id)) ++ p.value("reason").map(r => "reason" -> J.str(r)))
    val event = checkedAppend(root, p, "task.release", data)
    println(s"released task $id  (${event.id})")

  // --------------------------------------------------------- focus

  /** Opens the task of an open issue or bug with the same id, if needed. */
  private def taskFor(root: Path, p: Parsed, id: String): Unit =
    val state = loadState(root)
    if !state.tasks.contains(id) then
      state.docs.get(id).filter(d => workKinds(d.kind) && d.status == "open") match
        case Some(doc) =>
          checkedAppend(root, p, "task.open", J.obj("task" -> J.str(id), "title" -> J.str(doc.title)))
          println(s"opened task $id  ${doc.title}  (from ${doc.kind} $id)")
        case None => ()

  /** `okay focus [<id> | --new <title...> | --clear] [--session S]`: the
    * session works on one task, so the task context (not the project context)
    * is what it keeps true.
    */
  private def cmdFocus(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val session = p.value("session").orElse(Option(System.getenv("OKAY_SESSION")).filter(_.nonEmpty))
      .getOrElse(throw new CliError("no session: pass --session S (the hooks export OKAY_SESSION)"))
    val state = loadState(root)
    val current = state.sessions.getOrElse(session, throw new CliError(s"unknown session '$session'"))
    val arg = p.positional.drop(1).mkString(" ").trim
    if p.flag("clear") then
      checkedAppend(root, p, "session.focus", J.obj("session" -> J.str(session)))
      println(s"session $session: focus cleared (back on the project context)")
    else if !p.flag("new") && arg.isEmpty then
      current.task match
        case Some(t) => println(s"session $session: focused on task $t  ${state.tasks.get(t).map(_.title).getOrElse("")}")
        case None    => println(s"session $session: no focus (the project context)")
    else
      if arg.isEmpty then throw new CliError("usage: okay focus <id> | --new <title...> | --clear")
      val id =
        if p.flag("new") then
          val id = p.value("id").getOrElse(Util.unique(Util.slug(arg), state.allIds))
          checkedAppend(root, p, "task.open", J.obj("task" -> J.str(id), "title" -> J.str(arg)))
          println(s"opened task $id  $arg")
          id
        else
          taskFor(root, p, arg)
          if !loadState(root).tasks.contains(arg) then
            throw new CliError(s"unknown task '$arg' (use --new <title> to create one)")
          arg
      val title = loadState(root).tasks(id).title
      ensureTaskContext(root, p, id, title)
      val agent = actor(p)
      loadState(root).tasks(id).claim match
        case Some(c) if c.agent == agent => ()
        case Some(c) if !c.staleAt(Time.nowIso()) =>
          println(s"warning  task $id is claimed by ${c.agent} (heartbeat ${c.heartbeat}); not claiming it")
        case _ =>
          checkedAppend(root, p, "task.claim", J.obj("task" -> J.str(id), "agent" -> J.str(agent), "force" -> J.bool(true)))
          println(s"claimed task $id for $agent")
      checkedAppend(root, p, "session.focus", J.obj("session" -> J.str(session), "task" -> J.str(id)))
      println(s"session $session: focused on task $id")
      println()
      print(taskBrief(root, id))

  // --------------------------------------------------------- task contexts

  /** Kinds of documents that are work items (a task may be opened for them). */
  private val workKinds = Set("issue", "bug")

  def taskContextId(item: String): String = s"context-$item"

  private def taskContextTemplate(item: String, title: String): String =
    s"""# Context: $title
      |
      |Task `$item`. The agent working on this task rewrites this document before
      |it stops (`okay task context $item set --file <path>`): goal, done, next,
      |decisions, open questions, files that matter.
      |
      |## State
      |
      |Not started.""".stripMargin

  private def ensureTaskContext(root: Path, p: Parsed, item: String, title: String): Unit =
    val state = loadState(root)
    val id = taskContextId(item)
    if !state.docs.contains(id) then
      val path = s"${Journal.dirName(root)}/contexts/$item.md"
      val data = J.obj(
        "doc" -> J.str(id),
        "kind" -> J.str("task-context"),
        "title" -> J.str(s"Context: $title"),
        "path" -> J.str(path),
        "body" -> J.str(taskContextTemplate(item, title))
      )
      checkedAppend(root, p, "doc.put", data)
      writeDoc(root, loadState(root).docs(id))
      println(s"created task-context $id  $path")

  private def closeTaskContext(root: Path, p: Parsed, item: String): Unit =
    val id = taskContextId(item)
    loadState(root).docs.get(id).filter(_.status == "open").foreach { _ =>
      checkedAppend(root, p, "doc.close", J.Obj(Vector("doc" -> J.str(id)) ++ p.value("outcome").map(o => "outcome" -> J.str(o))))
      writeDoc(root, loadState(root).docs(id))
    }

  private def itemTitle(state: State, item: String): Option[String] =
    state.tasks.get(item).map(_.title).orElse(state.docs.get(item).filter(d => workKinds(d.kind)).map(_.title))

  /** `okay task context <id> [show|set <text>|--file PATH|history|diff]`. */
  private def cmdTaskContext(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val item = req(p.positional.drop(2).headOption, "task id")
    val id = taskContextId(item)
    p.positional.drop(3).headOption.getOrElse("show") match
      case "show" =>
        val doc = loadState(root).docs.getOrElse(id, throw new CliError(s"task '$item' has no context yet ('okay task context $item set' creates it)"))
        if p.flag("json") then println(J.render(Codec.docToJson(doc, withBody = true)))
        else print(Markdown.render(docFrontmatter(doc), doc.body))
      case "set" =>
        val text = p.value("file") match
          case Some(file) => readText(cwd.resolve(file).toAbsolutePath.normalize)
          case None       => p.positional.drop(4).mkString(" ").trim
        if text.trim.isEmpty then throw new CliError(s"usage: okay task context $item set <text...> | --file PATH")
        val state = loadState(root)
        val title = itemTitle(state, item).getOrElse(throw new CliError(s"unknown task '$item'"))
        ensureTaskContext(root, p, item, title)
        val doc = loadState(root).docs(id)
        if doc.status != "open" then throw new CliError(s"the context of '$item' is ${doc.status}")
        val event = appendDocBody(root, p, doc, text)
        println(s"updated $id  (${event.id})")
      case "history" => printHistory(root, id, p.flag("json"))
      case "diff"    => printDiff(root, id, p)
      case other     => throw new CliError(s"unknown task context command '$other' (show|set|history|diff)")

  /** Everything an agent needs to start (or resume) one task: the project
    * context, the task, and the task's own context.
    */
  private def cmdTaskBrief(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val item = req(p.positional.drop(2).headOption, "task id")
    print(taskBrief(root, item))

  def taskBrief(root: Path, item: String): String =
    val state = loadState(root)
    val title = itemTitle(state, item).getOrElse(throw new CliError(s"unknown task '$item'"))
    val sb = new StringBuilder
    def line(s: String = ""): Unit = sb.append(s).append('\n')
    line(s"# Task `$item`: $title")
    line()
    line(s"Project `${state.name}`. Claim the task (`okay task claim $item`), keep the claim")
    line(s"alive (`okay task heartbeat $item`), and before you stop rewrite the task")
    line(s"context (`okay task context $item set --file <path>`). Do not rewrite the")
    line("project context; the agent that started you does that.")
    state.docs.values.find(d => d.kind == "context" && d.status == "open").foreach { d =>
      line()
      line("## Project context")
      line()
      line(d.body.trim)
    }
    line()
    line("## Task")
    line()
    state.tasks.get(item).foreach { t =>
      line(s"- task: ${t.status}" + t.claim.fold("")(c => s", claimed by ${c.agent} (heartbeat ${c.heartbeat}${c.next.fold("")(n => s", next: $n")})"))
    }
    state.docs.get(item).filter(d => workKinds(d.kind)).foreach { d =>
      line(s"- ${d.kind}: ${d.status}, ${d.path}")
      if d.body.trim.nonEmpty then
        line()
        line(d.body.trim)
    }
    line()
    line("## Task context")
    line()
    state.docs.get(taskContextId(item)) match
      case Some(d) => line(d.body.trim)
      case None    => line("(none yet)")
    sb.toString

  // ------------------------------------------------------------------ git

  /** Commits the project state (the metadata directory) to git, and nothing else. */
  private def cmdCommit(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val journal = loadJournal(root)
    val message = p.value("message").getOrElse {
      s"okay: project history (${journal.events.size} events, head ${journal.head.map(_.id).getOrElse("-")})"
    }
    Git.commitHistory(root, message) match
      case Right(Some(hash)) => println(s"committed ${Journal.dirName(root)}  $hash")
      case Right(None)       => println(s"nothing to commit in ${Journal.dirName(root)}")
      case Left(error)       => throw new CliError(s"commit: $error")

  // ------------------------------------------------------------- fact store

  private def cmdState(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    p.positional.drop(1).headOption.getOrElse("get") match
      case "get" =>
        val facts = stateAt(root, p).facts
        val selected = p.positional.drop(2).foldLeft(Option(facts))((j, key) => j.flatMap(_.field(key)))
        println(selected.fold("null")(j => if p.flag("json") then J.render(j) else J.renderPretty(j)))
      case "update" =>
        val raw = p.value("file") match
          case Some(file) => readText(cwd.resolve(file).toAbsolutePath.normalize)
          case None       => p.positional.drop(2).mkString(" ")
        val patch = J.parse(raw).fold(e => throw new CliError(s"invalid JSON patch: $e"), identity)
        val event = checkedAppend(root, p, "state.patch", J.obj("patch" -> patch))
        println(J.renderPretty(loadState(root).facts))
        Console.err.println(s"(${event.id})")
      case "reset" =>
        val event = checkedAppend(root, p, "state.reset", J.obj())
        println(s"state reset  (${event.id})")
      case "history" =>
        val journal = loadJournal(root)
        journal.events.filter(_.tpe.startsWith("state.")).foreach { e =>
          println(s"${pad(e.id, 10)} ${pad(e.ts, 20)} ${pad(e.actor, 16)} ${e.tpe}  ${e.data.field("patch").fold("")(J.render)}")
        }
      case other => throw new CliError(s"unknown state command '$other' (get|update|reset|history)")

  private def cmdSessionStart(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val agent = req(p.positional.drop(2).headOption, "agent")
    val id = p.value("id").getOrElse(Util.unique(Util.slug(agent), state.sessions.keySet))
    val data = J.Obj(
      Vector("session" -> J.str(id), "agent" -> J.str(agent)) ++
        p.value("task").map(t => "task" -> J.str(t))
    )
    val event = checkedAppend(root, p, "session.start", data)
    println(s"started session $id  $agent  (${event.id})")

  private def cmdSessionEnd(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "session id")
    val data = J.Obj(
      Vector("session" -> J.str(id)) ++ p.value("summary").map(s => "summary" -> J.str(s))
    )
    val event = checkedAppend(root, p, "session.end", data)
    println(s"ended session $id  (${event.id})")

  private def cmdNote(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val text = p.positional.drop(1).mkString(" ").trim
    if text.isEmpty then throw new CliError("usage: okay note <text...>")
    val id = Util.unique(Util.slug(text, 24), state.notes.map(_.id).toSet)
    val tags = p.all("tag")
    val data = J.Obj(
      Vector(
        "note" -> J.str(id),
        "text" -> J.str(text),
        "tags" -> J.Arr(tags.map(J.str))
      ) ++ p.value("scope").map(s => "scope" -> J.str(s))
    )
    val event = checkedAppend(root, p, "note.add", data)
    println(s"noted $id  (${event.id})")

  private def cmdRename(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val name = p.positional.drop(1).mkString(" ").trim
    if name.isEmpty then throw new CliError("usage: okay rename <name...>")
    val event = checkedAppend(root, p, "project.rename", J.obj("name" -> J.str(name)))
    println(s"renamed project to $name  (${event.id})")

  private def cmdWorktreeRetarget(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "worktree id")
    val branch = req(p.positional.drop(2).drop(1).headOption, "branch")
    val event = checkedAppend(
      root,
      p,
      "worktree.retarget",
      J.obj("worktree" -> J.str(id), "branch" -> J.str(branch))
    )
    println(s"retargeted worktree $id -> $branch  (${event.id})")

  // ------------------------------------------------------------ markdown docs

  private val docKinds = Set("issue", "spec", "backlog", "sprint", "context", "chat", "bug", "task-context")

  private val bugTemplate =
    """## Repro
      |
      |## Expected
      |
      |## Actual
      |
      |## Notes
      |""".stripMargin

  private def cmdDocNew(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val kind = req(p.positional.drop(2).headOption, "kind (issue|bug|spec|backlog|sprint)")
    val title = p.positional.drop(3).mkString(" ").trim
    if title.isEmpty then throw new CliError("usage: okay doc new <kind> <title...>")
    if !docKinds.contains(kind) then
      throw new CliError(s"unknown doc kind '$kind' (issue|bug|spec|backlog|sprint)")
    val id = p.value("id").getOrElse {
      if kind == "backlog" || kind == "sprint" || kind == "context" then Util.unique(kind, state.allIds)
      else Util.unique(Util.slug(title), state.allIds)
    }
    val path = kind match
      case "backlog" => s"${Journal.dirName(root)}/backlog.md"
      case "sprint"  => s"${Journal.dirName(root)}/sprint.md"
      case "context" => s"${Journal.dirName(root)}/context.md"
      case "chat"    => s"${Journal.dirName(root)}/chats/$id.md"
      case "issue"   => s"${Journal.dirName(root)}/issues/$id.md"
      case "bug"     => s"${Journal.dirName(root)}/bugs/$id.md"
      case "task-context" => s"${Journal.dirName(root)}/contexts/${id.stripPrefix("context-")}.md"
      case _         => s"${Journal.dirName(root)}/specs/$id.md"
    val file = Journal.docFile(root, path)
    val ownedByArchived =
      state.docs.values.exists(d => Journal.docKey(d.path) == Journal.docKey(path) && d.status == "archived")
    if Files.exists(file) && !ownedByArchived then throw new CliError(s"file already exists: $file")
    val data = J.obj(
      "doc" -> J.str(id),
      "kind" -> J.str(kind),
      "title" -> J.str(title),
      "path" -> J.str(path),
      "body" -> J.str(if kind == "bug" then s"# $title\n\n$bugTemplate" else "")
    )
    val event = checkedAppend(root, p, "doc.put", data)
    writeDoc(root, loadState(root).docs(id))
    println(s"created $kind $id  $path  (${event.id})")
    if kind == "issue" || kind == "bug" then ensureTaskContext(root, p, id, title)

  private def cmdDocList(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val docs = state.docs.values.toVector
      .filter(d => p.value("kind").forall(_ == d.kind))
      .filter(d => p.value("status").forall(_ == d.status))
      .sortBy(d => (kindOrder(d.kind), d.id))
    if p.flag("json") then println(J.render(J.Arr(docs.map(d => Codec.docToJson(d)))))
    else if docs.isEmpty then println("no docs")
    else
      docs.foreach { d =>
        println(s"${pad(d.id, 24)} ${pad(d.kind, 8)} ${pad(d.status, 9)} ${pad(d.title, 32)} ${d.path}")
      }

  private def cmdDocShow(p: Parsed, cwd: Path): Unit = showDoc(p, cwd, None)

  private def showDoc(p: Parsed, cwd: Path, expectedKind: Option[String]): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "doc id")
    val state = stateAt(root, p)
    val doc = state.docs.getOrElse(id, throw new CliError(s"unknown doc '$id'"))
    expectedKind.foreach { kind =>
      if doc.kind != kind then throw new CliError(s"'$id' is a ${doc.kind}, not a $kind")
    }
    if p.flag("json") then println(J.render(Codec.docToJson(doc, withBody = true)))
    else print(Markdown.render(docFrontmatter(doc), doc.body))

  private def stateAt(root: Path, p: Parsed): State =
    val events = loadJournal(root).events
    p.value("at") match
      case Some(raw) =>
        val seq = raw.toLongOption.getOrElse(throw new CliError(s"not a number: $raw"))
        foldState(events.takeWhile(_.seq <= seq))
      case None => foldState(events)

  // ------------------------------------------------------ versions and diffs

  private final case class DocVersion(
      seq: Long,
      id: String,
      ts: String,
      tpe: String,
      added: Int,
      removed: Int,
      lines: Int,
      detail: String
  )

  private def cmdDocHistory(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "doc id")
    printHistory(root, id, p.flag("json"))

  private def printHistory(root: Path, id: String, json: Boolean): Unit =
    val journal = loadJournal(root)
    val relevant = journal.events.filter(e => e.data.strField("doc").contains(id))
    if relevant.isEmpty then throw new CliError(s"no events for doc '$id'")
    var previous = ""
    val versions = relevant.map { event =>
      event.tpe match
        case "doc.put" =>
          val body = event.data.strField("body").getOrElse(previous)
          val (added, removed) = Diff.stats(previous, body)
          previous = body
          DocVersion(event.seq, event.id, event.ts, event.tpe, added, removed, lineCount(body), "")
        case "doc.append" =>
          val text = event.data.strField("text").getOrElse("")
          val body = if previous.isEmpty then text else s"$previous\n\n$text"
          val (added, removed) = Diff.stats(previous, body)
          previous = body
          DocVersion(event.seq, event.id, event.ts, event.tpe, added, removed, lineCount(body), "")
        case _ =>
          DocVersion(
            event.seq,
            event.id,
            event.ts,
            event.tpe,
            0,
            0,
            lineCount(previous),
            event.data.strField("outcome").getOrElse(event.tpe.stripPrefix("doc."))
          )
    }
    if json then
      val rows = versions.map { v =>
        J.obj(
          "seq" -> J.num(v.seq),
          "id" -> J.str(v.id),
          "ts" -> J.str(v.ts),
          "type" -> J.str(v.tpe),
          "added" -> J.num(v.added.toLong),
          "removed" -> J.num(v.removed.toLong),
          "lines" -> J.num(v.lines.toLong),
          "detail" -> J.str(v.detail)
        )
      }
      println(J.render(J.Arr(rows)))
    else
      versions.foreach { v =>
        val stats = if v.tpe == "doc.put" || v.tpe == "doc.append" then s"+${v.added}/-${v.removed}" else ""
        println(s"${pad(v.id, 10)} ${pad(v.ts, 20)} ${pad(v.tpe, 12)} ${pad(stats, 12)} ${pad(s"${v.lines} lines", 10)} ${v.detail}")
      }

  private def cmdDocDiff(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "doc id")
    printDiff(root, id, p)

  private def printDiff(root: Path, id: String, p: Parsed): Unit =
    val journal = loadJournal(root)
    val puts = journal.events.filter(e =>
      (e.tpe == "doc.put" || e.tpe == "doc.append") && e.data.strField("doc").contains(id)
    )
    if puts.isEmpty then throw new CliError(s"no versions of doc '$id'")
    val latest = puts.last.seq
    val previous = puts.dropRight(1).lastOption.map(_.seq).getOrElse(-1L)
    val fromSeq = p.value("from").map(parseSeq).getOrElse(previous)
    val toSeq = p.value("to").map(parseSeq).getOrElse(latest)
    def bodyAt(seq: Long): String =
      if seq < 0 then ""
      else foldState(journal.events.takeWhile(_.seq <= seq)).docs.get(id).map(_.body).getOrElse("")
    val fromLabel = if fromSeq < 0 then s"$id@none" else s"$id@$fromSeq"
    val toLabel = s"$id@$toSeq"
    val output = Diff.unified(bodyAt(fromSeq), bodyAt(toSeq), fromLabel, toLabel)
    if output.isEmpty then println(s"no changes between $fromLabel and $toLabel")
    else print(output)

  private def parseSeq(raw: String): Long =
    raw.toLongOption.getOrElse(throw new CliError(s"not a number: $raw"))

  private def lineCount(body: String): Int = body.split("\n", -1).length

  // ------------------------------------------------------- snapshot cache

  private def cmdSnapshot(p: Parsed, cwd: Path): Unit =
    p.positional.drop(1).headOption.getOrElse("show") match
      case "show"    => cmdSnapshotShow(p, cwd)
      case "capture" => cmdSnapshotCapture(p, cwd)
      case "clear"   => cmdSnapshotClear(p, cwd)
      case other     => throw new CliError(s"unknown snapshot command '$other' (show|capture|clear)")

  private def cmdSnapshotCapture(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val journal = loadJournal(root)
    val state = foldState(journal.events)
    orFail(Snapshot.write(root, journal, state))
    println(s"snapshot  seq ${state.lastSeq}  ${state.eventCount}/${journal.events.size} events")

  private def cmdSnapshotShow(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val journal = loadJournal(root)
    Snapshot.read(root, journal) match
      case Some(state) =>
        println(
          s"snapshot  seq ${state.lastSeq}  ${state.eventCount}/${journal.events.size} events  tail ${journal.events.size - state.eventCount}"
        )
      case None =>
        if Files.exists(Snapshot.file(root)) then println("snapshot  invalid or stale (ignored)")
        else println("snapshot  none")

  private def cmdSnapshotClear(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    if Snapshot.clear(root) then println("snapshot cleared") else println("no snapshot")

  private def cmdSchema(p: Parsed, cwd: Path): Unit =
    val text = J.renderPretty(Schema.document) + "\n"
    if p.flag("write") then
      val root = project(p, cwd)
      val file = root.resolve("schema").resolve("journal.schema.json")
      Files.createDirectories(file.getParent)
      Files.write(file, text.getBytes(UTF_8))
      println(s"wrote ${Util.relPath(root, file)}")
    else print(text)

  private def cmdHistory(p: Parsed, cwd: Path): Unit =
    p.positional.drop(1).headOption match
      case Some("merge") => cmdHistoryMerge(p, cwd)
      case _             => throw new CliError("usage: okay history merge <journal|project> [--dry-run]")

  private def cmdHistoryMerge(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val raw = req(p.positional.drop(2).headOption, "source journal or project")
    val source = cwd.resolve(raw).toAbsolutePath.normalize
    val journalPath =
      if Files.isDirectory(source) then Journal.file(source)
      else source
    val dryRun = p.flag("dry-run")
    val report = orFail(Journal.merge(root, journalPath, dryRun, actor(p)))
    if dryRun then println("dry run: nothing written")
    println(s"origin     ${report.origin} shared events")
    println(s"tails      local ${report.localTail}, remote ${report.remoteTail}  (${report.order})")
    println(
      s"merged     ${report.merged} events  (${report.duplicates} duplicate(s) dropped, ${report.seqCollisions} seq collision(s))"
    )
    report.backup.foreach(path => println(s"backup     $path"))
    if !dryRun then
      Snapshot.clear(root)
      println("snapshot   cleared")

  private def cmdExport(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val to = req(p.value("to"), "--to <file>")
    val target = cwd.resolve(to).toAbsolutePath.normalize
    val report = orFail(Archive.build(root))
    try
      Option(target.getParent).foreach(parent => Files.createDirectories(parent))
      Files.write(target, (J.renderPretty(report.json) + "\n").getBytes(UTF_8))
    catch case e: Exception => throw new CliError(s"cannot write $target: ${e.getMessage}")
    println(s"exported ${report.events} events and ${report.files} files to $target")

  private def cmdImport(p: Parsed, cwd: Path): Unit =
    val file = req(p.positional.drop(1).headOption, "archive file")
    val source = cwd.resolve(file).toAbsolutePath.normalize
    val target = p.value("root").map(r => cwd.resolve(r).toAbsolutePath.normalize).getOrElse(cwd)
    val text =
      try readText(source)
      catch case e: Exception => throw new CliError(s"cannot read $source: ${e.getMessage}")
    val json = orFail(J.parse(text))
    val report = orFail(Archive.restore(target, json))
    println(s"imported ${report.project}: ${report.events} events, ${report.files} files into $target")

  /** `git merge` calls this for files in the metadata directory (see
    * `.gitattributes` written by `okay install`): `%O %A %B %P`.
    */
  private def cmdMergeDriver(p: Parsed, cwd: Path): Unit =
    val usage = "usage: okay merge-driver journal|view <ancestor> <ours> <theirs> [<path>]"
    val args = p.positional.drop(1)
    if args.length < 4 then throw new CliError(usage)
    val ours = cwd.resolve(args(2))
    val theirs = cwd.resolve(args(3))
    args(0) match
      case "journal" =>
        val report = orFail(Journal.mergeFiles(ours, theirs))
        Console.err.println(
          s"okay: merged the journal (${report.localTail} + ${report.remoteTail} events after ${report.origin} shared); run 'okay doc sync' to refresh the documents"
        )
      case "view" =>
        args.lift(4).filter(_.endsWith(".md")).foreach(path => Git.markStaleView(cwd, path))
      case _ => throw new CliError(usage)

  private def cmdDocSync(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val check = p.flag("check")
    val pending = syncDocs(root, p, check)
    if check then
      if pending.isEmpty then println("docs in sync")
      else
        pending.foreach(change => println(s"dirty     $change"))
        throw new ExitCode(1)
    else if pending.isEmpty then println("docs in sync")
    else pending.foreach(change => println(s"synced    $change"))

  /** Imports markdown edits into the history and returns what changed (or
    * what would change with `check`). Warnings are printed.
    */
  private def syncDocs(root: Path, p: Parsed, check: Boolean): Vector[String] =
    val state = loadState(root)
    val changes = Vector.newBuilder[String]
    val warnings = Vector.newBuilder[String]
    val stale = Git.staleViews(root)
    def isStale(file: Path): Boolean = stale.nonEmpty && stale.contains(file.toRealPath())

    // Docs already in the history: is the file newer than the recorded body?
    state.docs.values.filter(_.status != "archived").toVector.sortBy(_.id).foreach { doc =>
      val file = Journal.docFile(root, doc.path)
      if !Files.exists(file) then changes += s"missing   ${doc.id}  ${doc.path}"
      else
        val parsed = Markdown.parse(readText(file))
        val body = Markdown.cleanBody(parsed.body)
        if isStale(file) then changes += s"stale     ${doc.id}  ${doc.path}"
        else
          if body != doc.body then changes += s"changed   ${doc.id}  ${doc.path}"
          parsed.get("title").filter(t => t.nonEmpty && t != doc.title).foreach { _ =>
            changes += s"retitled  ${doc.id}  ${doc.path}"
          }
          parsed.get("status").filter(s => s.nonEmpty && s != doc.status).foreach { s =>
            warnings += s"${doc.id}: frontmatter status '$s' is ignored (use 'okay doc close|archive')"
          }
          parsed.get("kind").filter(k => k.nonEmpty && k != doc.kind).foreach { k =>
            warnings += s"${doc.id}: frontmatter kind '$k' is ignored"
          }
    }

    // Markdown files that are not part of the history yet.
    val knownPaths = state.docs.values.map(d => Journal.docKey(d.path)).toSet
    val metadata = Journal.dir(root)
    val candidates =
      listMarkdown(metadata.resolve("issues")).map(path => "issue" -> path) ++
        listMarkdown(metadata.resolve("bugs")).map(path => "bug" -> path) ++
        listMarkdown(metadata.resolve("specs")).map(path => "spec" -> path) ++
        listMarkdown(metadata.resolve("chats")).map(path => "chat" -> path) ++
        listMarkdown(metadata.resolve("contexts")).map(path => "task-context" -> path) ++
        Vector(
          "backlog" -> metadata.resolve("backlog.md"),
          "sprint" -> metadata.resolve("sprint.md"),
          "context" -> metadata.resolve("context.md")
        ).filter { case (_, path) => Files.exists(path) }
    candidates
      .filter { case (_, path) => !knownPaths(Journal.docKey(Util.relPath(root, path))) }
      .foreach { case (kind, path) =>
        changes += s"new       $kind  ${Util.relPath(root, path)}"
      }

    val pending = changes.result()
    warnings.result().foreach(warning => println(s"warning  $warning"))
    if check then pending
    else
      state.docs.values.filter(_.status != "archived").toVector.sortBy(_.id).foreach { doc =>
        val file = Journal.docFile(root, doc.path)
        if Files.exists(file) && isStale(file) then writeDoc(root, doc)
        else if Files.exists(file) then
          val parsed = Markdown.parse(readText(file))
          val body = Markdown.cleanBody(parsed.body)
          val title = parsed.get("title").filter(_.nonEmpty)
          if body != doc.body || title.exists(_ != doc.title) then
            val data = J.Obj(
              Vector("doc" -> J.str(doc.id), "body" -> J.str(body)) ++
                title.map(t => "title" -> J.str(t))
            )
            checkedAppend(root, p, "doc.put", data)
            writeDoc(root, loadState(root).docs(doc.id))
      }
      candidates.foreach { case (kind, path) =>
        val relative = Util.relPath(root, path)
        val current = loadState(root)
        if !current.docs.values.exists(d => Journal.docKey(d.path) == Journal.docKey(relative)) then
          val parsed = Markdown.parse(readText(path))
          val title = parsed
            .get("title")
            .filter(_.nonEmpty)
            .orElse(Markdown.firstHeading(parsed.body))
            .getOrElse(path.getFileName.toString.stripSuffix(".md"))
          val base =
            if kind == "backlog" || kind == "sprint" then kind
            else if kind == "task-context" then taskContextId(path.getFileName.toString.stripSuffix(".md"))
            else Util.slug(title)
          val id = Util.unique(base, current.allIds)
          val data = J.obj(
            "doc" -> J.str(id),
            "kind" -> J.str(kind),
            "title" -> J.str(title),
            "path" -> J.str(relative),
            "body" -> J.str(Markdown.cleanBody(parsed.body))
          )
          checkedAppend(root, p, "doc.put", data)
          writeDoc(root, loadState(root).docs(id))
      }
      if stale.nonEmpty then Git.clearStaleViews(root)
      pending

  private def cmdWatch(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val interval = p.value("interval").flatMap(_.toLongOption).getOrElse(1000L)
    val once = p.flag("once")
    if once then println(s"watching $root: one pass")
    else println(s"watching $root every ${interval}ms (Ctrl-C to stop)")
    var running = true
    while running do
      try syncDocs(root, p, check = false).foreach(change => println(s"synced    $change"))
      catch case e: Exception => println(s"warning  ${e.getMessage}")
      if once then running = false
      else Thread.sleep(interval)

  private def cmdDocRender(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val docs = p.positional.drop(2).headOption match
      case Some(id) => Vector(state.docs.getOrElse(id, throw new CliError(s"unknown doc '$id'")))
      case None     => state.docs.values.filter(_.status != "archived").toVector.sortBy(_.id)
    docs.foreach { doc =>
      writeDoc(root, doc)
      println(s"wrote ${doc.path}")
    }

  private def cmdDocClose(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "doc id")
    val data = J.Obj(
      Vector("doc" -> J.str(id)) ++ p.value("outcome").map(o => "outcome" -> J.str(o))
    )
    val event = checkedAppend(root, p, "doc.close", data)
    writeDoc(root, loadState(root).docs(id))
    println(s"closed doc $id  (${event.id})")
    syncListItems(root, p, id, checked = true)
    val after = loadState(root)
    if after.docs.get(id).exists(d => workKinds(d.kind)) then
      after.tasks.get(id).filter(_.status == "open").foreach { _ =>
        checkedAppend(root, p, "task.close", data.copy(fields = data.fields.map {
          case ("doc", v) => "task" -> v
          case other      => other
        }))
        println(s"closed task $id")
      }
      closeTaskContext(root, p, id)

  private def cmdDocArchive(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "doc id")
    val event = checkedAppend(root, p, "doc.archive", J.obj("doc" -> J.str(id)))
    writeDoc(root, loadState(root).docs(id))
    println(s"archived doc $id  (${event.id})")

  private def cmdDocReopen(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val id = req(p.positional.drop(2).headOption, "doc id")
    val event = checkedAppend(root, p, "doc.reopen", J.obj("doc" -> J.str(id)))
    writeDoc(root, loadState(root).docs(id))
    println(s"reopened doc $id  (${event.id})")
    syncListItems(root, p, id, checked = false)

  private def syncListItems(root: Path, p: Parsed, docId: String, checked: Boolean): Unit =
    if p.flag("no-lists") || Option(System.getenv("OKAY_NO_LIST_SYNC")).contains("1") then ()
    else
      val state = loadState(root)
      val lists = state.docs.values
        .filter(d => (d.kind == "backlog" || d.kind == "sprint") && d.status == "open")
        .toVector
      ListSync.updates(lists, state.docs.keySet, docId, checked).foreach { update =>
        try
          val event = appendDocBody(root, p, update.list, update.body)
          val verb = if checked then "checked" else "unchecked"
          println(s"$verb $docId in ${update.list.kind}  (${event.id})")
        catch case e: Exception => println(s"warning  ${update.list.kind}: ${e.getMessage}")
      }

  // --------------------------------------------------- backlog and sprint

  private def cmdList(p: Parsed, cwd: Path, kind: String): Unit =
    p.positional.drop(1).headOption.getOrElse("list") match
      case "list"            => cmdListShow(p, cwd, kind)
      case "add"             => cmdListAdd(p, cwd, kind)
      case "done"            => cmdListCheck(p, cwd, kind, checked = true)
      case "undo"            => cmdListCheck(p, cwd, kind, checked = false)
      case "remove" | "drop" => cmdListRemove(p, cwd, kind)
      case other =>
        throw new CliError(s"unknown $kind command '$other' (list|add|done|undo|remove)")

  private def cmdListShow(p: Parsed, cwd: Path, kind: String): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val list = activeDoc(state, kind)
    val items = Checklist.parse(list.body, state.docs.keySet)
    if p.flag("json") then
      val json = J.obj(
        "doc" -> Codec.docToJson(list),
        "items" -> J.Arr(items.map { item =>
          J.obj(
            "checked" -> J.bool(item.checked),
            "ref" -> item.ref.map(J.str).getOrElse(J.Null),
            "text" -> J.str(item.text),
            "status" -> item.ref.flatMap(state.docs.get).map(d => J.str(d.status)).getOrElse(J.Null)
          )
        })
      )
      println(J.render(json))
    else
      println(s"$kind  ${list.title}  (${items.count(_.checked)}/${items.size} done)")
      if items.isEmpty then println("  (empty)")
      items.foreach { item =>
        val ref = item.ref.getOrElse("-")
        val status = item.ref.flatMap(state.docs.get).map(_.status).getOrElse("?")
        println(s"  ${item.marker} ${pad(ref, 24)} ${pad(status, 8)} ${item.text}")
      }

  private def cmdListAdd(p: Parsed, cwd: Path, kind: String): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val list = activeDoc(state, kind)
    val ref = req(p.positional.drop(2).headOption, "doc id")
    val target = state.docs.getOrElse(ref, throw new CliError(s"unknown doc '$ref'"))
    val text = p.value("note").getOrElse(target.title)
    val body = Markdown.cleanBody(Checklist.add(list.body, ref, text, state.docs.keySet))
    if body == Markdown.cleanBody(list.body) then
      throw new CliError(s"'$ref' is already in $kind '${list.id}'")
    val event = appendDocBody(root, p, list, body)
    println(s"added $ref to ${list.id}  (${event.id})")

  private def cmdListCheck(p: Parsed, cwd: Path, kind: String, checked: Boolean): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val list = activeDoc(state, kind)
    val ref = req(p.positional.drop(2).headOption, "doc id")
    val body = orFail(Checklist.setChecked(list.body, ref, checked, state.docs.keySet))
    val event = appendDocBody(root, p, list, body)
    val verb = if checked then "checked" else "unchecked"
    println(s"$verb $ref in ${list.id}  (${event.id})")

  private def cmdListRemove(p: Parsed, cwd: Path, kind: String): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val list = activeDoc(state, kind)
    val ref = req(p.positional.drop(2).headOption, "doc id")
    val body = orFail(Checklist.remove(list.body, ref, state.docs.keySet))
    val event = appendDocBody(root, p, list, body)
    println(s"removed $ref from ${list.id}  (${event.id})")

  private def activeDoc(state: State, kind: String): Doc =
    state.docs.values
      .filter(d => d.kind == kind && d.status == "open")
      .toVector
      .sortBy(_.createdAt)
      .lastOption
      .getOrElse(
        throw new CliError(s"no active $kind document (create one with 'okay doc new $kind \"...\"')")
      )

  private def appendDocBody(root: Path, p: Parsed, doc: Doc, body: String): Event =
    val data = J.obj("doc" -> J.str(doc.id), "body" -> J.str(Markdown.cleanBody(body)))
    val event = checkedAppend(root, p, "doc.put", data)
    writeDoc(root, loadState(root).docs(doc.id))
    event

  // ------------------------------------------------- context and chat logs

  private def cmdContext(p: Parsed, cwd: Path): Unit =
    p.positional.drop(1).headOption.getOrElse("show") match
      case "show"    => cmdContextShow(p, cwd)
      case "set"     => cmdContextSet(p, cwd)
      case "history" => printHistory(project(p, cwd), "context", p.flag("json"))
      case "diff"    => printDiff(project(p, cwd), "context", p)
      case other     => throw new CliError(s"unknown context command '$other' (show|set|history|diff)")

  private def cmdContextShow(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val doc = activeDoc(stateAt(root, p), "context")
    if p.flag("json") then println(J.render(Codec.docToJson(doc, withBody = true)))
    else print(Markdown.render(docFrontmatter(doc), doc.body))

  /** Replaces the whole context: this is the end result of a session. */
  private def cmdContextSet(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val text = p.value("file") match
      case Some(file) => readText(cwd.resolve(file).toAbsolutePath.normalize)
      case None       => p.positional.drop(2).mkString(" ").trim
    if text.trim.isEmpty then throw new CliError("usage: okay context set <text...> | --file PATH")
    val body = Markdown.cleanBody(text)
    state.docs.values.find(d => d.kind == "context" && d.status == "open") match
      case Some(doc) =>
        val event = appendDocBody(root, p, doc, body)
        println(s"updated context ${doc.id}  (${event.id})")
      case None =>
        val data = J.obj(
          "doc" -> J.str("context"),
          "kind" -> J.str("context"),
          "title" -> J.str("Project context"),
          "path" -> J.str(s"${Journal.dirName(root)}/context.md"),
          "body" -> J.str(body)
        )
        val event = checkedAppend(root, p, "doc.put", data)
        writeDoc(root, loadState(root).docs("context"))
        println(s"created context context  (${event.id})")

  private def cmdChat(p: Parsed, cwd: Path): Unit =
    p.positional.drop(1).headOption.getOrElse("list") match
      case "new"    => cmdChatNew(p, cwd)
      case "list"   => cmdChatList(p, cwd)
      case "show"   => cmdChatShow(p, cwd)
      case "append" => cmdChatAppend(p, cwd)
      case other    => throw new CliError(s"unknown chat command '$other' (new|list|show|append)")

  private def cmdChatNew(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val rawTitle = p.positional.drop(2).mkString(" ").trim
    val id = p.value("id").getOrElse {
      if rawTitle.isEmpty then throw new CliError("usage: okay chat new --id <session> [--title T]")
      Util.unique(Util.slug(rawTitle), state.allIds)
    }
    val title = if rawTitle.nonEmpty then rawTitle else id
    val path = s"${Journal.dirName(root)}/chats/$id.md"
    if Files.exists(Journal.docFile(root, path)) then
      throw new CliError(s"file already exists: ${Journal.docFile(root, path)}")
    val data = J.obj(
      "doc" -> J.str(id),
      "kind" -> J.str("chat"),
      "title" -> J.str(title),
      "path" -> J.str(path),
      "body" -> J.str("")
    )
    val event = checkedAppend(root, p, "doc.put", data)
    writeDoc(root, loadState(root).docs(id))
    println(s"started chat $id  $path  (${event.id})")

  private def cmdChatList(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val chats = state.docs.values.filter(_.kind == "chat").toVector.sortBy(_.createdAt)
    if p.flag("json") then println(J.render(J.Arr(chats.map(d => Codec.docToJson(d)))))
    else if chats.isEmpty then println("no chats")
    else
      chats.foreach { chat =>
        println(s"${pad(chat.id, 28)} ${pad(chat.status, 9)} ${pad(chat.title, 36)} ${chat.path}")
      }

  private def cmdChatShow(p: Parsed, cwd: Path): Unit = showDoc(p, cwd, Some("chat"))

  private def cmdChatAppend(p: Parsed, cwd: Path): Unit =
    val root = project(p, cwd)
    val state = loadState(root)
    val id = req(p.positional.drop(2).headOption, "chat id")
    val text = p.positional.drop(3).mkString(" ").trim
    if text.isEmpty then throw new CliError("usage: okay chat append <id> <text...>")
    val doc = state.docs.getOrElse(id, throw new CliError(s"unknown doc '$id'"))
    if doc.kind != "chat" then throw new CliError(s"'$id' is a ${doc.kind}, not a chat")
    val event = checkedAppend(root, p, "doc.append", J.obj("doc" -> J.str(id), "text" -> J.str(Markdown.cleanBody(text))))
    writeDoc(root, loadState(root).docs(id))
    println(s"appended to chat $id  (${event.id})")

  private def docFrontmatter(doc: Doc): Vector[(String, String)] =
    Vector(
      "id" -> doc.id,
      "kind" -> doc.kind,
      "title" -> doc.title,
      "status" -> doc.status,
      "created" -> doc.createdAt,
      "updated" -> doc.updatedAt
    ) ++ doc.outcome.map(outcome => "outcome" -> outcome)

  private def writeDoc(root: Path, doc: Doc): Unit =
    val file = Journal.docFile(root, doc.path)
    Option(file.getParent).foreach(parent => Files.createDirectories(parent))
    Files.write(file, Markdown.render(docFrontmatter(doc), doc.body).getBytes(UTF_8))

  private def readText(path: Path): String = new String(Files.readAllBytes(path), UTF_8)

  private def listMarkdown(dir: Path): Vector[Path] =
    if !Files.isDirectory(dir) then Vector.empty
    else
      val stream = Files.list(dir)
      try
        stream.iterator().asScala
          .filter(path => Files.isRegularFile(path) && path.getFileName.toString.endsWith(".md"))
          .toVector
          .sortBy(_.toString)
      finally stream.close()

  private def kindOrder(kind: String): Int = kind match
    case "backlog" => 0
    case "sprint"  => 1
    case "issue"   => 2
    case "bug"     => 3
    case "task-context" => 5
    case "spec"    => 4
    case _         => 5

  // ----------------------------------------------------------------- output

  private def printStatus(root: Path, journal: Journal, state: State): Unit =
    val head = journal.head
    val headHash = journal.lines.lastOption.map(line => Util.sha256Hex(line).take(8)).getOrElse("-")
    println(s"project   ${state.name}")
    println(s"root      $root")
    println(s"history   ${state.eventCount} events  head ${head.map(_.id).getOrElse("-")}  $headHash")
    val cached = Snapshot.read(root, journal)
    println(
      s"snapshot  ${cached.fold("none")(st => s"seq ${st.lastSeq}  ${st.eventCount}/${journal.events.size} events")}"
    )
    println(s"created   ${state.createdAt}")
    println()
    println(s"repos (${state.repos.size})")
    state.repos.values.toVector.sortBy(_.id).foreach { repo =>
      val path = Util.storedPath(root, repo.path)
      val status = Git.treeStatus(path)
      val where =
        if !status.exists then "missing"
        else status.branch.getOrElse(if status.isGit then "?" else "not git")
      println(s"  ${pad(repo.id, 20)} ${pad(repo.kind, 5)} ${pad(where, 16)} $path")
    }
    println()
    println(s"worktrees (${state.worktrees.size})")
    state.worktrees.values.toVector.sortBy(_.id).foreach { worktree =>
      val path = Util.storedPath(root, worktree.path)
      val status = Git.treeStatus(path)
      val health =
        if !status.exists then "missing"
        else if !status.isGit then "not git"
        else if status.dirty > 0 then s"${status.dirty} changed"
        else "clean"
      println(s"  ${pad(worktree.id, 24)} ${pad(worktree.repo, 12)} ${pad(worktree.branch, 18)} ${pad(health, 12)} $path")
    }
    val open = state.openTasks
    println()
    println(s"tasks (${open.size} open / ${state.tasks.size - open.size} closed)")
    open.foreach { task =>
      val claim = task.claim.fold("")(c => s"  ${claimLabel(c)}")
      println(s"  ${pad(task.id, 24)} ${task.title}${task.worktree.fold("")(w => s"  [$w]")}$claim")
    }
    println()
    println(s"sessions (${state.activeSessions.size} active / ${state.sessions.size} total)")
    state.activeSessions.foreach(session => println(s"  ${pad(session.id, 20)} ${session.agent}${session.task.fold("")(t => s"  task $t")}"))
    val issues = state.docs.values.filter(_.kind == "issue").toVector
    val specs = state.docs.values.count(_.kind == "spec")
    val ceremonies = state.docs.values
      .filter(d => (d.kind == "backlog" || d.kind == "sprint") && d.status != "archived")
      .toVector
      .sortBy(d => kindOrder(d.kind))
    println()
    println(s"docs (${state.docs.size})")
    val bugs = state.docs.values.filter(_.kind == "bug").toVector
    println(s"  issues  ${issues.count(_.status == "open")} open / ${issues.count(_.status == "closed")} closed    bugs  ${bugs.count(_.status == "open")} open    specs  $specs")
    val contextDoc = state.docs.values.find(d => d.kind == "context" && d.status == "open")
    val chats = state.docs.values.count(_.kind == "chat")
    println(s"  context ${contextDoc.fold("none")(d => s"${d.id}  updated ${d.updatedAt}")}")
    println(s"  chats   $chats")
    ceremonies.foreach { d =>
      val items = Checklist.parse(d.body, state.docs.keySet)
      val progress = if items.isEmpty then "" else s"  ${items.count(_.checked)}/${items.size} done"
      println(s"  ${pad(d.kind, 8)} ${d.title}$progress")
    }
    (bugs ++ issues).filter(_.status == "open").sortBy(d => (d.kind, d.id)).foreach { d =>
      println(s"  ${pad(d.id, 24)} ${pad(d.kind, 6)} ${d.title}")
    }
    state.facts match
      case J.Obj(fields) if fields.nonEmpty =>
        println()
        println(s"state (${fields.size} keys)  ${fields.map(_._1).mkString(", ")}")
      case _ => ()
    if state.notes.nonEmpty then
      println()
      println(s"notes (${state.notes.size})")
      state.notes.takeRight(5).foreach(note => println(s"  ${note.ts}  ${note.text}"))

  // ---------------------------------------------------------------- helpers

  private def project(p: Parsed, cwd: Path): Path =
    p.value("root") match
      case Some(root) => cwd.resolve(root).toAbsolutePath.normalize
      case None =>
        Journal.findRoot(cwd).getOrElse(
          throw new CliError(s"not inside an okay-project (no ${Journal.DirName}/${Journal.FileName}); run 'okay init'")
        )

  private def loadJournal(root: Path): Journal = orFail(Journal.parse(root))

  private def loadState(root: Path): State = orFail(Journal.loadState(root))

  private def foldState(events: Vector[Event]): State =
    Fold.fold(events).fold(error => throw new CliError(error.render), identity)

  def actor(p: Parsed): String =
    p.value("actor")
      .orElse(Option(System.getenv("OKAY_ACTOR")))
      .getOrElse {
        val user = Option(System.getenv("USER")).getOrElse("user")
        s"cli:$user"
      }

  /** Appends only if the event is valid against the history read under the
    * journal lock.
    */
  private def checkedAppend(root: Path, p: Parsed, tpe: String, data: J): Event =
    orFail(
      Journal.append(
        root,
        actor(p),
        tpe,
        data,
        (events, event) =>
          Fold
            .fold(events)
            .left
            .map(e => s"history is invalid at event ${e.seq + 1}: ${e.message}")
            .flatMap(state => Fold.applyTo(state, event).left.map(_.message))
            .map(_ => ())
      )
    )

  private def liveState(root: Path, state: State): J =
    val repos = state.repos.values.toVector.sortBy(_.id).map { repo =>
      repo.id -> treeJson(Git.treeStatus(Util.storedPath(root, repo.path)))
    }
    val worktrees = state.worktrees.values.toVector.sortBy(_.id).map { worktree =>
      worktree.id -> treeJson(Git.treeStatus(Util.storedPath(root, worktree.path)))
    }
    J.obj("repos" -> J.Obj(repos), "worktrees" -> J.Obj(worktrees))

  private def treeJson(status: Git.TreeStatus): J =
    J.obj(
      "exists" -> J.bool(status.exists),
      "git" -> J.bool(status.isGit),
      "branch" -> status.branch.map(J.str).getOrElse(J.Null),
      "head" -> status.head.map(J.str).getOrElse(J.Null),
      "dirty" -> J.num(status.dirty.toLong)
    )

  private def pad(value: String, width: Int): String =
    if value.length >= width then value else value + " " * (width - value.length)

  private def req[A](value: Option[A], what: String): A =
    value.getOrElse(throw new CliError(s"missing $what"))

  private def orFail[A](either: Either[String, A]): A =
    either.fold(message => throw new CliError(message), identity)

  private val usageText =
    """okay-project - a project is its history
      |
      |usage: okay <command> [options]
      |
      |commands:
      |  init [--name N] [--legacy-dir]          create .okay/project (or .okay-project) here
      |  status [--json]                         current state, derived from history
      |  log [--limit N] [--type PREFIX] [--json] recent events
      |  doctor [--json]                        verify history and recorded paths
      |  note <text...> [--tag T]... [--scope S] record a note
      |  rename <name...>                       rename the project
      |  doc new <kind> <title...> [--id ID]    kind: issue|bug|spec|backlog|sprint
      |  doc list [--kind K] [--status S] [--json]
      |  doc show <id> [--at SEQ] [--json]
      |  doc history <id> [--json]              every version of a document
      |  doc diff <id> [--from SEQ] [--to SEQ]  unified diff between versions
      |  doc sync [--check]                    import edits made in the markdown files
      |  doc render [<id>]                     rewrite the files from the history
      |  doc close <id> [--outcome TEXT] [--no-lists]
      |  doc reopen <id> [--no-lists]
      |  doc archive <id>
      |
      |  backlog [list] [--json]                the active backlog checklist
      |  backlog add <doc-id> [--note TEXT]
      |  backlog done|undo <doc-id>
      |  backlog remove <doc-id>
      |  sprint [list] [--json]                 the active sprint checklist
      |  sprint add <doc-id> [--note TEXT]
      |  sprint done|undo <doc-id>
      |  sprint remove <doc-id>
      |
      |  context [show] [--at SEQ] [--json]       the compact canonical context
      |  context set <text...> | --file PATH      rewrite it (the end of a session)
      |  context history [--json]                every version of the context
      |  context diff [--from SEQ] [--to SEQ]    what changed between versions
      |  chat new --id <session> [--title T]      start a raw session log
      |  chat list [--json]
      |  chat show <id> [--at SEQ] [--json]
      |  chat append <id> <text...>              append to the raw log
      |  snapshot [show]                        state cache status
      |  snapshot capture                       fold once and cache the state
      |  snapshot clear
      |  schema [--write]                      print or write the journal JSON Schema
      |  history merge <journal|project> [--dry-run]  combine a forked history
      |  merge-driver journal|view %O %A %B %P        git merge driver (set up by install)
      |  watch [--interval MS] [--once]         import markdown edits as they happen
      |  version                                print the version
      |  help                                   this text
      |
      |  repo add <id> <path> [--kind git|dir] [--url U] [--default-branch B]
      |  repo list [--json]
      |  repo remove <id>
      |
      |  worktree add <repo> <branch> [--id ID] [--path P] [--purpose T] [--base REF] [--git]
      |  worktree list [--json]
      |  worktree remove <id> [--git] [--force]
      |  worktree retarget <id> <branch>
      |
      |  focus [<id> | --new <title...> | --clear] [--session S]  work this session on one task
      |  task open <title...> [--id ID] [--worktree W] [--parent T]
      |  task close <id> [--outcome TEXT]
      |  task list [--json]
      |  task claim <id> [--agent A] [--force] [--next T]   take a task (stale after 45 min)
      |  task heartbeat <id> [--progress T] [--next T]      keep the claim alive
      |  task release <id> [--reason T]
      |
      |  state [get] [<key>...] [--json] [--at SEQ]  the project fact store
      |  state update <json-merge-patch> | --file PATH
      |  state reset
      |  state history
      |
      |  install [--global] [--bin PATH] [--plugins] [--no-hooks] [--no-mcp]
      |                                         wire okay into this project for agents
      |  hook session-start|stop|session-end   Claude Code hook entry points (stdin JSON)
      |  mcp                                    MCP server over stdio
      |  commit [--message M]                   commit the metadata directory (only) to git
      |
      |  session start <agent> [--id ID] [--task T]
      |  session end <id> [--summary TEXT]
      |
      |global options:
      |  --root DIR    project root (default: search upward from the current directory)
      |  --actor NAME  who records the event (default: $OKAY_ACTOR or cli:$USER)
      |  --json        machine readable output where supported
      |""".stripMargin
