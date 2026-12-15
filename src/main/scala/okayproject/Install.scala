package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths, StandardCopyOption}

/** `okay install`: makes a project usable by agents.
  *
  * The binary is the global `okay` on PATH when there is one; otherwise a
  * project-local copy under `.okay-project/bin/`. The committed launcher
  * `.okay-project/bin/okay` picks between them, and every hook, MCP entry and
  * skill points at the launcher, so a fresh clone works either way. Skills are
  * installed from the binary itself (`Skills`), so they always match it.
  */
object Install:
  val Launcher: String = s"${Journal.DirName}/bin/okay"
  val LocalBinary: String = s"${Journal.DirName}/bin/okay-local"
  val PluginsUrl = "https://github.com/sergey-scherbina/agent-plugins"
  val PluginsDir = ".agents/plugins"
  private val HookMarker = s"$Launcher hook"
  private val BlockBegin = "<!-- okay-project:begin -->"
  private val BlockEnd = "<!-- okay-project:end -->"

  private def fail(message: String): Nothing = throw new Cli.CliError(message)

  def run(p: Cli.Parsed, cwd: Path): Unit =
    val home = Paths.get(Option(System.getenv("HOME")).getOrElse(fail("HOME is not set")))
    val bin = p.value("bin").map(b => cwd.resolve(b).toAbsolutePath.normalize)
    bin.foreach(b => if !Files.isRegularFile(b) then fail(s"no such binary: $b"))
    if p.flag("global") then installGlobal(home, bin)
    else installProject(p, cwd, bin)

  private def installGlobal(home: Path, bin: Option[Path]): Unit =
    bin match
      case Some(b) =>
        val target = home.resolve(".local/bin/okay")
        copyExecutable(b, target)
        println(s"binary   $target")
      case None =>
        if findOnPath("okay", None).isEmpty then fail("--global needs --bin PATH (no okay on PATH)")
    writeSkills(home.resolve(".claude/skills"))

  private def installProject(p: Cli.Parsed, cwd: Path, bin: Option[Path]): Unit =
    val root = p.value("root").map(r => cwd.resolve(r).toAbsolutePath.normalize)
      .orElse(Journal.findRoot(cwd))
      .getOrElse(cwd)
    if !Files.isRegularFile(Journal.file(root)) then
      val name = Option(root.getFileName).map(_.toString).getOrElse("project")
      Journal.init(root, name, Cli.actor(p)).fold(fail, _ => println(s"init     $root"))
    writeLauncher(root)
    val global = findOnPath("okay", Some(root.resolve(s"${Journal.DirName}/bin")))
    bin match
      case Some(b) =>
        copyExecutable(b, root.resolve(LocalBinary))
        println(s"binary   $LocalBinary (local copy)")
      case None =>
        global match
          case Some(g) => println(s"binary   $g (global)")
          case None if Files.isRegularFile(root.resolve(LocalBinary)) => println(s"binary   $LocalBinary (local copy)")
          case None => println("warning  no okay on PATH and no local copy; rerun with --bin PATH")
    writeIgnore(root)
    writeSkills(root.resolve(".claude/skills"))
    if !p.flag("no-hooks") then
      updateJson(root.resolve(".claude/settings.json"))(withHooks(_, p.flag("log-prompts")))
      println("hooks    .claude/settings.json  SessionStart, Stop, SessionEnd" + (if p.flag("log-prompts") then ", UserPromptSubmit" else ""))
    if !p.flag("no-mcp") then
      updateJson(root.resolve(".mcp.json"))(withMcp)
      println("mcp      .mcp.json  server 'okay'")
    if p.flag("plugins") then connectPlugins(root)
    val agents = writeAgentsBlock(root, Files.isDirectory(root.resolve(PluginsDir)))
    println(s"agents   $agents")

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
    val file = root.resolve(Launcher)
    Files.createDirectories(file.getParent)
    Files.write(file, launcherScript.getBytes(UTF_8))
    chmodX(file)
    println(s"launcher $Launcher")

  private def writeIgnore(root: Path): Unit =
    val file = root.resolve(s"${Journal.DirName}/.gitignore")
    // Everything else under .okay-project/ is project state and is committed.
    val wanted = Vector("bin/okay-local", "journal.lock")
    val retired = Set("snapshot.json", ".hook-state/")
    val existing = if Files.exists(file) then readText(file).split("\n").toVector else Vector.empty
    val kept = existing.filter(line => line.nonEmpty && !retired(line))
    val lines = kept ++ wanted.filterNot(kept.contains)
    if lines != existing.filter(_.nonEmpty) || !Files.exists(file) then
      Files.write(file, (lines.mkString("\n") + "\n").getBytes(UTF_8))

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
  def withHooks(settings: J, logPrompts: Boolean): J =
    val ours = hookEvents ++ (if logPrompts then Vector("UserPromptSubmit" -> "prompt") else Vector.empty)
    def isOurs(group: J): Boolean = J.render(group).contains(HookMarker)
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
            "command" -> J.str(s"\"$$CLAUDE_PROJECT_DIR\"/$Launcher hook $name"),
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

  def withMcp(config: J): J =
    val servers = config.field("mcpServers").getOrElse(J.Obj(Vector.empty))
    val okay = J.obj(
      "command" -> J.str("sh"),
      "args" -> J.arr(J.str("-c"), J.str(s"exec \"$${CLAUDE_PROJECT_DIR:-.}\"/$Launcher mcp"))
    )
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

  def agentsBlock(plugins: Boolean): String =
    val pluginLine =
      if plugins then
        "\n- Process skills (scrumban, bugs, policy, multi-agent, spec-dev, ...) are in\n  `.agents/plugins/`; read `.agents/plugins/AGENTS.md` for the index. Record\n  their artefacts in okay: boards -> backlog/sprint, BUGS.md -> `bug` docs,\n  claim files -> `okay task claim`, facts -> `okay state` (the only fact store).\n"
      else "\n"
    s"""$BlockBegin
       |## Project history (okay-project)
       |
       |The plan, context and history of this project live in `.okay-project/` and
       |are written only through `okay` (the CLI, `.okay-project/bin/okay` when `okay`
       |is not on PATH, or the `okay` MCP server). Skills: `okay-project`, `okay-context`.
       |
       |- Start: `okay context`, `okay sprint`, `okay state` (the SessionStart hook
       |  prints them and opens your chat log).
       |- Work: `okay task claim <id>` before starting, `okay task heartbeat <id>`
       |  while working, `okay note` for decisions, `okay chat append <session> ...`
       |  for the raw log, `okay doc new bug|issue ...` for findings.
       |- Finish: `okay task close`, `okay doc close`, then rewrite the context with
       |  `okay context set --file <path>`.
       |- All of `.okay-project/` is project state and is committed (`okay commit`;
       |  the session hooks do it at start and end).
       |- Never edit `.okay-project/journal.jsonl` by hand.""".stripMargin + pluginLine + BlockEnd

  /** Writes or replaces the okay block in AGENTS.md (or CLAUDE.md). */
  private def writeAgentsBlock(root: Path, plugins: Boolean): String =
    val agents = root.resolve("AGENTS.md")
    val claude = root.resolve("CLAUDE.md")
    val file = if Files.exists(agents) || !Files.exists(claude) then agents else claude
    val block = agentsBlock(plugins)
    val text = if Files.exists(file) then readText(file) else ""
    val begin = text.indexOf(BlockBegin)
    val end = text.indexOf(BlockEnd)
    val updated =
      if begin >= 0 && end > begin then text.take(begin) + block + text.drop(end + BlockEnd.length)
      else if text.isEmpty then block + "\n"
      else text.stripSuffix("\n") + "\n\n" + block + "\n"
    Files.write(file, updated.getBytes(UTF_8))
    root.relativize(file).toString
