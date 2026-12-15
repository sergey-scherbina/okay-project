package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths, StandardCopyOption}

/** `okay install`: makes a project usable by agents.
  *
  * Two modes. **Global** (the default when `okay` is on PATH): hooks and the MCP
  * entry call `okay` itself and the skills live in `~/.claude/skills`; nothing
  * binary is kept in the project. **Launcher** (`--launcher`, `--bin PATH`, or
  * no global `okay`): a committed `<dir>/bin/okay` runs the global `okay`, else
  * the project-local copy `<dir>/bin/okay-local`, and the skills are written to
  * `.claude/skills/` from the binary itself (`Skills`).
  */
object Install:
  def launcher(root: Path): String = s"${Journal.dirName(root)}/bin/okay"
  def localBinary(root: Path): String = s"${Journal.dirName(root)}/bin/okay-local"
  val PluginsUrl = "https://github.com/sergey-scherbina/agent-plugins"
  val PluginsDir = ".agents/plugins"
  private val BlockBegin = "<!-- okay-project:begin -->"
  private val BlockEnd = "<!-- okay-project:end -->"

  private def fail(message: String): Nothing = throw new Cli.CliError(message)

  def run(p: Cli.Parsed, cwd: Path): Unit =
    val home = Paths.get(Option(System.getenv("HOME")).getOrElse(fail("HOME is not set")))
    val bin = p.value("bin").map(b => cwd.resolve(b).toAbsolutePath.normalize)
    bin.foreach(b => if !Files.isRegularFile(b) then fail(s"no such binary: $b"))
    if p.flag("global") then installGlobal(home, bin)
    else installProject(p, cwd, bin, home)

  private def installGlobal(home: Path, bin: Option[Path]): Unit =
    bin match
      case Some(b) =>
        val target = home.resolve(".local/bin/okay")
        copyExecutable(b, target)
        println(s"binary   $target")
      case None =>
        if findOnPath("okay", None).isEmpty then fail("--global needs --bin PATH (no okay on PATH)")
    writeSkills(home.resolve(".claude/skills"))
    writeAgents(home.resolve(".claude/agents"))
    writeCommands(home.resolve(".claude/commands"))

  private def installProject(p: Cli.Parsed, cwd: Path, bin: Option[Path], home: Path): Unit =
    val root = p.value("root").map(r => cwd.resolve(r).toAbsolutePath.normalize)
      .orElse(Journal.findRoot(cwd))
      .getOrElse(cwd)
    if !Files.isRegularFile(Journal.file(root)) then
      val name = Option(root.getFileName).map(_.toString).getOrElse("project")
      val dirName = if p.flag("legacy-dir") then Journal.LegacyDirName else Journal.DirName
      Journal.init(root, name, Cli.actor(p), dirName).fold(fail, _ => println(s"init     $root/$dirName"))
    val global = findOnPath("okay", Some(root.resolve(s"${Journal.dirName(root)}/bin")))
    val useLauncher = p.flag("launcher") || bin.isDefined || global.isEmpty
    if useLauncher then
      writeLauncher(root)
      bin match
        case Some(b) =>
          copyExecutable(b, root.resolve(localBinary(root)))
          println(s"binary   ${localBinary(root)} (local copy)")
        case None =>
          global match
            case Some(g) => println(s"binary   $g (global, through the launcher)")
            case None if Files.isRegularFile(root.resolve(localBinary(root))) => println(s"binary   ${localBinary(root)} (local copy)")
            case None => println("warning  no okay on PATH and no local copy; rerun with --bin PATH")
      writeSkills(root.resolve(".claude/skills"))
      writeAgents(root.resolve(".claude/agents"))
      writeCommands(root.resolve(".claude/commands"))
    else
      println(s"binary   ${global.get} (global)")
      dropOwnFile(root.resolve(launcher(root)), _ == launcherScript)
      Skills.files.foreach { case (relative, _) =>
        val name = relative.takeWhile(_ != '/')
        dropOwnFile(root.resolve(".claude/skills").resolve(relative), _.startsWith(s"---\nname: $name\n"))
      }
      Skills.agents.foreach { case (relative, _) =>
        val name = relative.stripSuffix(".md")
        dropOwnFile(root.resolve(".claude/agents").resolve(relative), _.startsWith(s"---\nname: $name\n"))
      }
      writeAgents(home.resolve(".claude/agents"))
      Skills.commands.foreach { case (relative, text) =>
        val description = text.linesIterator.slice(1, 2).toVector
        dropOwnFile(root.resolve(".claude/commands").resolve(relative), _.linesIterator.slice(1, 2).toVector == description)
      }
      writeCommands(home.resolve(".claude/commands"))
      println(s"skills   ${home.resolve(".claude/skills")} (global)")
    writeIgnore(root)
    writeMergeDrivers(root, useLauncher)
    if !p.flag("no-hooks") then
      updateJson(root.resolve(".claude/settings.json"))(withHooks(_, p.flag("log-prompts"), hookCommand(root, useLauncher)))
      println("hooks    .claude/settings.json  SessionStart, Stop, SessionEnd, UserPromptSubmit" + (if p.flag("log-prompts") then " (logs prompts)" else ""))
    if !p.flag("no-mcp") then
      updateJson(root.resolve(".mcp.json"))(withMcp(_, mcpEntry(root, useLauncher)))
      println("mcp      .mcp.json  server 'okay'")
    if p.flag("plugins") then connectPlugins(root)
    val agents = writeAgentsBlock(root, Files.isDirectory(root.resolve(PluginsDir)), useLauncher)
    println(s"agents   $agents")

  /** Drops a file okay itself wrote (recognised by `ours`: the launcher by its
    * exact text, a skill by its own name in the frontmatter) and, if that leaves
    * it empty, the one directory that held it. Anything else is left alone.
    */
  private def dropOwnFile(file: Path, ours: String => Boolean): Unit =
    if Files.isRegularFile(file) && ours(readText(file)) then
      Files.delete(file)
      val parent = file.getParent
      val empty = { val s = Files.list(parent); try !s.iterator().hasNext finally s.close() }
      if empty then Files.delete(parent)

  def hookCommand(root: Path, useLauncher: Boolean): String => String =
    name =>
      if useLauncher then s"\"$$CLAUDE_PROJECT_DIR\"/${launcher(root)} hook $name"
      else s"okay hook $name || true"

  def mcpEntry(root: Path, useLauncher: Boolean): J =
    if useLauncher then
      J.obj(
        "command" -> J.str("sh"),
        "args" -> J.arr(J.str("-c"), J.str(s"exec \"$${CLAUDE_PROJECT_DIR:-.}\"/${launcher(root)} mcp"))
      )
    else J.obj("command" -> J.str("okay"), "args" -> J.arr(J.str("mcp")))

  // ------------------------------------------------------------------ files

  val launcherScript: String =
    """#!/bin/sh
      |# okay launcher (written by `okay install`): the global okay when one is on
      |# PATH, otherwise the project-local copy next to this script.
      |dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
      |old_ifs=$IFS
      |IFS=:
      |for d in $PATH; do
      |  if [ -n "$d" ] && [ "$d" != "$dir" ] && [ -x "$d/okay" ] && [ ! -d "$d/okay" ]; then
      |    IFS=$old_ifs
      |    exec "$d/okay" "$@"
      |  fi
      |done
      |IFS=$old_ifs
      |if [ -x "$dir/okay-local" ]; then exec "$dir/okay-local" "$@"; fi
      |# A hook must never break the agent: without a binary it does nothing.
      |if [ "${1:-}" = "hook" ]; then cat >/dev/null 2>&1; exit 0; fi
      |echo "okay: not installed; see https://github.com/sergey-scherbina/okay-project#install" >&2
      |exit 127
      |""".stripMargin

  private def writeLauncher(root: Path): Unit =
    val file = root.resolve(launcher(root))
    Files.createDirectories(file.getParent)
    Files.write(file, launcherScript.getBytes(UTF_8))
    chmodX(file)
    println(s"launcher ${launcher(root)}")

  private def writeIgnore(root: Path): Unit =
    val file = Journal.dir(root).resolve(".gitignore")
    // Everything else in the metadata directory is project state and is committed.
    val wanted = Vector("bin/okay-local", "journal.lock")
    val retired = Set("snapshot.json", ".hook-state/")
    val existing = if Files.exists(file) then readText(file).split("\n").toVector else Vector.empty
    val kept = existing.filter(line => line.nonEmpty && !retired(line))
    val lines = kept ++ wanted.filterNot(kept.contains)
    if lines != existing.filter(_.nonEmpty) || !Files.exists(file) then
      Files.write(file, (lines.mkString("\n") + "\n").getBytes(UTF_8))

  val gitAttributes: Vector[String] = Vector(
    "journal.jsonl merge=okay-journal",
    "snapshot.json merge=okay-view",
    "*.md merge=okay-view"
  )

  /** Branches that both appended to the journal merge without a conflict:
    * `<dir>/.gitattributes` (committed) names the drivers, the clone's git
    * config defines them. Without the config git falls back to a text merge.
    */
  private def writeMergeDrivers(root: Path, useLauncher: Boolean): Unit =
    val file = Journal.dir(root).resolve(".gitattributes")
    val existing = if Files.exists(file) then readText(file).split("\n").toVector.filter(_.nonEmpty) else Vector.empty
    val lines = existing ++ gitAttributes.filterNot(existing.contains)
    if lines != existing || !Files.exists(file) then
      Files.write(file, (lines.mkString("\n") + "\n").getBytes(UTF_8))
    if Git.exec(root, "rev-parse", "--git-dir").ok then
      val okay = if useLauncher then shellQuote(root.resolve(launcher(root)).toAbsolutePath.normalize.toString) else "okay"
      Vector("journal" -> "okay journal merge", "view" -> "okay document view (rendered by doc sync)").foreach {
        case (kind, name) =>
          Git.exec(root, "config", s"merge.okay-$kind.name", name)
          Git.exec(root, "config", s"merge.okay-$kind.driver", s"$okay merge-driver $kind %O %A %B %P")
      }
      println(s"merge    ${Journal.dirName(root)}/.gitattributes  git drivers okay-journal, okay-view")

  private def shellQuote(s: String): String =
    if s.forall(c => c.isLetterOrDigit || "/._-+".contains(c)) then s else "'" + s.replace("'", "'\\''") + "'"

  /** Slash commands (`/focus`), embedded like the skills. */
  def writeCommands(dir: Path): Unit =
    Skills.commands.foreach { case (relative, text) =>
      val file = dir.resolve(relative)
      Files.createDirectories(file.getParent)
      Files.write(file, text.getBytes(UTF_8))
    }
    println(s"command  $dir  ${Skills.commands.map("/" + _._1.stripSuffix(".md")).mkString(", ")}")

  /** Subagent definitions (`okay-task`), embedded like the skills. */
  def writeAgents(dir: Path): Unit =
    Skills.agents.foreach { case (relative, text) =>
      val file = dir.resolve(relative)
      Files.createDirectories(file.getParent)
      Files.write(file, text.getBytes(UTF_8))
    }
    println(s"subagent $dir  ${Skills.agents.map(_._1.stripSuffix(".md")).mkString(", ")}")

  def writeSkills(dir: Path): Unit =
    Skills.files.foreach { case (relative, text) =>
      val file = dir.resolve(relative)
      Files.createDirectories(file.getParent)
      Files.write(file, text.getBytes(UTF_8))
    }
    println(s"skills   $dir  ${Skills.files.map(_._1.takeWhile(_ != '/')).mkString(", ")}")

  private def copyExecutable(from: Path, to: Path): Unit =
    Files.createDirectories(to.getParent)
    if from.toAbsolutePath.normalize != to.toAbsolutePath.normalize then
      Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING)
    chmodX(to)

  private def chmodX(file: Path): Unit =
    try new ProcessBuilder("chmod", "+x", file.toString).inheritIO().start().waitFor()
    catch case _: Exception => ()

  /** The first executable `name` on PATH, skipping `except`. */
  def findOnPath(name: String, except: Option[Path]): Option[Path] =
    Option(System.getenv("PATH")).getOrElse("").split(":").toVector
      .filter(_.nonEmpty)
      .map(d => Paths.get(d).toAbsolutePath.normalize)
      .filterNot(d => except.exists(e => e.toAbsolutePath.normalize == d))
      .map(_.resolve(name))
      .find(f => Files.isRegularFile(f) && Files.isExecutable(f))

  private def readText(path: Path): String = new String(Files.readAllBytes(path), UTF_8)

  private def updateJson(file: Path)(change: J => J): Unit =
    val current =
      if Files.exists(file) then
        J.parse(readText(file)).fold(e => fail(s"cannot parse $file: $e"), identity)
      else J.Obj(Vector.empty)
    Files.createDirectories(file.getParent)
    Files.write(file, (J.renderPretty(change(current)) + "\n").getBytes(UTF_8))

  private def withField(obj: J, key: String, value: J): J = obj match
    case J.Obj(fields) =>
      if fields.exists(_._1 == key) then J.Obj(fields.map { case (k, v) => if k == key then (k, value) else (k, v) })
      else J.Obj(fields :+ (key -> value))
    case _ => J.obj(key -> value)

  // ------------------------------------------------------------------ hooks

  val hookEvents: Vector[(String, String)] =
    Vector("SessionStart" -> "session-start", "Stop" -> "stop", "SessionEnd" -> "session-end")

  /** Replaces okay's hook groups and keeps everything else. */
  def withHooks(settings: J, logPrompts: Boolean, command: String => String): J =
    val ours = hookEvents :+ ("UserPromptSubmit" -> (if logPrompts then "prompt --log" else "prompt"))
    def isOurs(group: J): Boolean = J.render(group).contains("okay hook ")
    val cleaned: Vector[(String, J)] = settings.field("hooks") match
      case Some(J.Obj(fields)) =>
        fields
          .map {
            case (event, J.Arr(groups)) => event -> J.Arr(groups.filterNot(isOurs))
            case other                  => other
          }
          .filter {
            case (_, J.Arr(groups)) => groups.nonEmpty
            case _                  => true
          }
      case _ => Vector.empty
    val hooks = ours.foldLeft(cleaned) { case (acc, (event, name)) =>
      val group = J.obj(
        "hooks" -> J.arr(
          J.obj(
            "type" -> J.str("command"),
            "command" -> J.str(command(name)),
            "timeout" -> J.num(30)
          )
        )
      )
      acc.indexWhere(_._1 == event) match
        case -1 => acc :+ (event -> J.arr(group))
        case i =>
          val groups = acc(i)._2 match
            case J.Arr(items) => items
            case _            => Vector.empty
          acc.updated(i, event -> J.Arr(groups :+ group))
    }
    val env = settings.field("env").getOrElse(J.Obj(Vector.empty))
    val withActor = if env.field("OKAY_ACTOR").isDefined then env else withField(env, "OKAY_ACTOR", J.str("agent:claude"))
    withField(withField(settings, "env", withActor), "hooks", J.Obj(hooks))

  def withMcp(config: J, okay: J): J =
    val servers = config.field("mcpServers").getOrElse(J.Obj(Vector.empty))
    withField(config, "mcpServers", withField(servers, "okay", okay))

  // ---------------------------------------------------------------- plugins

  private def connectPlugins(root: Path): Unit =
    val dir = root.resolve(PluginsDir)
    if Files.isDirectory(dir) then println(s"plugins  $PluginsDir (already present)")
    else
      Files.createDirectories(dir.getParent)
      val inGit = Git.exec(root, "rev-parse", "--git-dir").ok
      val result =
        if inGit then Git.exec(root, "submodule", "add", PluginsUrl, PluginsDir)
        else Git.exec(root, "clone", "--depth", "1", PluginsUrl, PluginsDir)
      if !result.ok then fail(s"cannot fetch $PluginsUrl: ${result.out}")
      println(s"plugins  $PluginsDir (${if inGit then "submodule" else "clone"})")

  // ------------------------------------------------------------- AGENTS.md

  def agentsBlock(plugins: Boolean, dir: String = Journal.DirName, useLauncher: Boolean = false): String =
    val pluginLine =
      if plugins then
        "\n- Process skills (scrumban, bugs, policy, multi-agent, spec-dev, ...) are in\n  `.agents/plugins/`; read `.agents/plugins/AGENTS.md` for the index. Record\n  their artefacts in okay: boards -> backlog/sprint, BUGS.md -> `bug` docs,\n  claim files -> `okay task claim`, facts -> `okay state` (the only fact store).\n"
      else "\n"
    val via = if useLauncher then s", `$dir/bin/okay` when `okay` is not on PATH" else ""
    s"""$BlockBegin
       |## Project history (okay-project)
       |
       |The plan, context and history of this project live in `$dir/` and
       |are written only through `okay` (the CLI$via, or the `okay` MCP server).
       |Skills: `okay-project`, `okay-context`.
       |
       |- Start: `okay context`, `okay sprint`, `okay state` (the SessionStart hook
       |  prints them and opens your chat log).
       |- Tasks: every task (an okay task, issue or bug) has its own context
       |  (`okay task context <id>`). Work each task in an `okay-task` subagent
       |  (prompt: the task id): it starts from `okay task brief <id>` (project
       |  context + task + task context) and rewrites the task context before it
       |  returns. To work on a task interactively, `okay focus <id>` (`/focus`;
       |  `--new "<title>"` creates it): then keep its task context true, not the
       |  project context, until `okay focus --clear`.
       |- Work: `okay task claim <id>` before starting, `okay task heartbeat <id>`
       |  while working, `okay note` for decisions, `okay chat append <session> ...`
       |  for the raw log, `okay doc new bug|issue ...` for findings.
       |- Finish: `okay task close`, `okay doc close`, then rewrite the context with
       |  `okay context set --file <path>`.
       |- All of `$dir/` is project state and is committed (`okay commit`;
       |  the session hooks do it at start and end).
       |- Never edit `$dir/journal.jsonl` by hand.""".stripMargin + pluginLine + BlockEnd

  /** Writes or replaces the okay block in AGENTS.md (or CLAUDE.md). */
  private def writeAgentsBlock(root: Path, plugins: Boolean, useLauncher: Boolean): String =
    val agents = root.resolve("AGENTS.md")
    val claude = root.resolve("CLAUDE.md")
    val file = if Files.exists(agents) || !Files.exists(claude) then agents else claude
    val block = agentsBlock(plugins, Journal.dirName(root), useLauncher)
    val text = if Files.exists(file) then readText(file) else ""
    val begin = text.indexOf(BlockBegin)
    val end = text.indexOf(BlockEnd)
    val updated =
      if begin >= 0 && end > begin then text.take(begin) + block + text.drop(end + BlockEnd.length)
      else if text.isEmpty then block + "\n"
      else text.stripSuffix("\n") + "\n\n" + block + "\n"
    Files.write(file, updated.getBytes(UTF_8))
    root.relativize(file).toString
