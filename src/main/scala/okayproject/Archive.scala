package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** A portable, self-contained project archive: the raw journal lines plus
  * every markdown file of the metadata directory.
  *
  * The journal is kept verbatim so the hash chain survives the trip; the files
  * are kept as text so unsynced edits are not lost. File paths are relative to
  * the metadata directory, like stored document paths. The cache, the lock and
  * backups are not part of an archive.
  */
object Archive:
  val Format = "okay-project-archive"
  val Version = 1L

  final case class ExportReport(json: J, events: Int, files: Int)
  final case class ImportReport(project: String, events: Int, files: Int)

  def build(root: Path): Either[String, ExportReport] =
    Journal.parse(root).flatMap { journal =>
      Fold.fold(journal.events).left.map(_.render).flatMap { state =>
        collectFiles(root).map { files =>
          val json = J.obj(
            "format" -> J.str(Format),
            "version" -> J.num(Version),
            "exportedAt" -> J.str(Time.nowIso()),
            "project" -> J.str(state.name),
            "journal" -> J.Arr(journal.lines.map(J.str)),
            "files" -> J.Arr(files.map { case (path, content) =>
              J.obj("path" -> J.str(path), "content" -> J.str(content))
            })
          )
          ExportReport(json, journal.events.length, files.length)
        }
      }
    }

  def restore(target: Path, json: J): Either[String, ImportReport] =
    Journal.DirNames.find(d => Files.exists(target.resolve(d))) match
      case Some(existing) =>
        Left(s"refusing to overwrite an existing project: ${target.resolve(existing)}")
      case None =>
        for
          format <- json.strField("format").toRight("not an okay archive: missing 'format'")
          _ <- if format == Format then Right(()) else Left(s"not an okay archive: format '$format'")
          version <- json.longField("version").toRight("not an okay archive: missing 'version'")
          _ <- if version == Version then Right(()) else Left(s"unsupported archive version: $version")
          project <- json.strField("project").toRight("archive: missing 'project'")
          journal <- json.arrField("journal").toRight("archive: missing 'journal'").flatMap { items =>
            val lines = items.collect { case J.Str(line) => line }
            if lines.length != items.length then Left("archive: 'journal' must be an array of strings")
            else Journal.parseLines(lines).map(_ => lines)
          }
          files <- json.arrField("files").toRight("archive: missing 'files'").flatMap { items =>
            items.foldLeft[Either[String, Vector[(String, String)]]](Right(Vector.empty)) { (acc, item) =>
              for
                sofar <- acc
                path <- item.strField("path").toRight("archive: file entry without 'path'")
                content <- item.strField("content").toRight("archive: file entry without 'content'")
                safe <- safePath(path)
              yield sofar :+ (safe -> content)
            }
          }
          _ <- write(target, journal, files)
        yield ImportReport(project, journal.length, files.length)

  private def write(
      target: Path,
      journal: Vector[String],
      files: Vector[(String, String)]
  ): Either[String, Unit] =
    try
      val metadata = target.resolve(Journal.DirName)
      Files.createDirectories(metadata)
      Files.write(metadata.resolve(Journal.FileName), (journal.mkString("\n") + "\n").getBytes(UTF_8))
      files.foreach { case (relative, content) =>
        val path = metadata.resolve(relative)
        Option(path.getParent).foreach(parent => Files.createDirectories(parent))
        Files.write(path, content.getBytes(UTF_8))
      }
      Right(())
    catch case e: Exception => Left(s"cannot write project: ${e.getMessage}")

  private def collectFiles(root: Path): Either[String, Vector[(String, String)]] =
    val metadata = Journal.dir(root)
    if !Files.exists(metadata) then Left(s"no $metadata")
    else
      try
        val stream = Files.walk(metadata)
        try
          val relative = stream.iterator().asScala
            .filter(path => Files.isRegularFile(path))
            .map(path => metadata.relativize(path).toString)
            .filter(include)
            .filterNot(isReserved)
            .toVector
            .sortBy(identity)
          Right(relative.map(rel => rel -> readText(metadata.resolve(rel))))
        finally stream.close()
      catch case e: Exception => Left(s"cannot read project files: ${e.getMessage}")

  /** Text artifacts worth moving: markdown documents and the git metadata. */
  private def include(relative: String): Boolean =
    relative.endsWith(".md") || relative == ".gitattributes" || relative == ".gitignore"

  private def isReserved(relative: String): Boolean =
    relative == Journal.FileName || relative == Journal.LockName ||
      relative == Snapshot.FileName || relative.startsWith(Journal.FileName + ".bak-")

  /** Only relative paths inside the metadata directory may be written. */
  private def safePath(raw: String): Either[String, String] =
    val path = java.nio.file.Paths.get(raw).normalize
    if path.isAbsolute then Left(s"archive: absolute path not allowed: $raw")
    else if path.startsWith("..") then Left(s"archive: path escapes the project: $raw")
    else if path.toString.isEmpty then Left("archive: empty path")
    else if isReserved(path.toString) then Left(s"archive: reserved path not allowed: $raw")
    else Right(path.toString)

  private def readText(path: Path): String = new String(Files.readAllBytes(path), UTF_8)
