package okayproject

import java.io.InputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

/** Thin wrapper around the git CLI. git stays an optional substrate: the
  * journal never depends on it.
  */
object Git:
  final case class Result(code: Int, out: String):
    def ok: Boolean = code == 0

  final case class TreeStatus(
      exists: Boolean,
      isGit: Boolean,
      branch: Option[String],
      head: Option[String],
      dirty: Int
  )

  def exec(cwd: Path, args: String*): Result =
    val command = (List("git", "-C", cwd.toString) ++ args).toArray
    try
      val builder = new ProcessBuilder(command*)
      builder.redirectErrorStream(true)
      val process = builder.start()
      val out = readAll(process.getInputStream)
      val code = process.waitFor()
      Result(code, out.trim)
    catch case e: Exception => Result(-1, Option(e.getMessage).getOrElse(e.toString))

  def treeStatus(path: Path): TreeStatus =
    if !Files.isDirectory(path) then TreeStatus(false, false, None, None, 0)
    else
      val branch = exec(path, "rev-parse", "--abbrev-ref", "HEAD")
      if !branch.ok then TreeStatus(true, false, None, None, 0)
      else
        val head = exec(path, "rev-parse", "--short", "HEAD")
        val dirty = exec(path, "status", "--porcelain")
        TreeStatus(
          true,
          true,
          Some(branch.out),
          if head.ok then Some(head.out) else None,
          if dirty.ok then dirty.out.split("\n", -1).count(_.nonEmpty) else 0
        )

  def worktreeAdd(repo: Path, path: Path, branch: String, base: Option[String]): Result =
    base match
      case Some(ref) => exec(repo, "worktree", "add", "-b", branch, path.toString, ref)
      case None      => exec(repo, "worktree", "add", path.toString, branch)

  def worktreeRemove(repo: Path, path: Path, force: Boolean): Result =
    val args = List("worktree", "remove") ++ (if force then List("--force") else Nil) ++ List(path.toString)
    exec(repo, args*)

  private val inProgress =
    Vector("MERGE_HEAD", "CHERRY_PICK_HEAD", "REVERT_HEAD", "rebase-merge", "rebase-apply", "sequencer")

  /** Commits the metadata directory (`.okay/project/`) and nothing else. `Right(None)` when there is
    * nothing to commit; a failure (not a repo, a merge in progress, a refusing
    * pre-commit hook) leaves the index as it was.
    */
  def commitHistory(root: Path, message: String): Either[String, Option[String]] =
    val dir = Journal.dirName(root)
    if !exec(root, "rev-parse", "--git-dir").ok then Left("not a git repository")
    else
      val busy = inProgress.find { marker =>
        val p = exec(root, "rev-parse", "--git-path", marker)
        p.ok && Files.exists(root.resolve(p.out))
      }
      busy match
        case Some(marker) => Left(s"git is in the middle of an operation ($marker); not committing")
        case None =>
          val add = exec(root, "add", "-A", "--", dir)
          if !add.ok then Left(add.out)
          else if exec(root, "diff", "--cached", "--quiet", "--", dir).ok then Right(None)
          else
            val commit = exec(root, "commit", "-q", "-m", message, "--", dir)
            if commit.ok then Right(Some(exec(root, "rev-parse", "--short", "HEAD").out))
            else
              exec(root, "reset", "-q", "--", dir)
              Left(commit.out)

  /** Views (markdown documents) that a merge kept as they were on our side
    * are listed in `<git dir>/okay-stale-views`; the next `doc sync` renders
    * them from the merged history instead of importing them.
    */
  val StaleViewsFile = "okay-stale-views"

  private def gitPath(cwd: Path, args: String*): Option[Path] =
    val r = exec(cwd, args*)
    if r.ok && r.out.nonEmpty then Some(java.nio.file.Paths.get(r.out)) else None

  private def staleFile(cwd: Path): Option[Path] =
    gitPath(cwd, "rev-parse", "--absolute-git-dir").map(_.resolve(StaleViewsFile))

  def markStaleView(cwd: Path, path: String): Unit =
    staleFile(cwd).foreach { file =>
      Files.write(
        file,
        (path + "\n").getBytes(UTF_8),
        java.nio.file.StandardOpenOption.CREATE,
        java.nio.file.StandardOpenOption.APPEND
      )
    }

  /** The marked views, as real paths. */
  def staleViews(cwd: Path): Set[Path] =
    (for
      file <- staleFile(cwd).filter(Files.isRegularFile(_))
      top <- gitPath(cwd, "rev-parse", "--show-toplevel")
    yield new String(Files.readAllBytes(file), UTF_8)
      .split("\n")
      .toVector
      .filter(_.nonEmpty)
      .map(line => top.resolve(line))
      .filter(Files.exists(_))
      .map(_.toRealPath())
      .toSet).getOrElse(Set.empty)

  def clearStaleViews(cwd: Path): Unit =
    staleFile(cwd).foreach(Files.deleteIfExists(_))

  private def readAll(in: InputStream): String =
    val buffer = new java.io.ByteArrayOutputStream
    val chunk = new Array[Byte](8192)
    var n = in.read(chunk)
    while n >= 0 do
      buffer.write(chunk, 0, n)
      n = in.read(chunk)
    new String(buffer.toByteArray, UTF_8)
