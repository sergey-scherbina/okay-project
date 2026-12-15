package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{FileAlreadyExistsException, Files, Path, StandardOpenOption}

/** The append-only history file: `.okay/project/journal.jsonl` (or
  * `.okay-project/journal.jsonl` in projects made before v0.12).
  *
  * One JSON event per line. Each event carries the SHA-256 of the previous
  * raw line in `prev`, so any edit to an earlier line breaks the chain.
  * Appends are serialized with a lock file so several agents can share a
  * project.
  */
final case class Journal(root: Path, events: Vector[Event], lines: Vector[String]):
  def head: Option[Event] = events.lastOption

object Journal:
  val DirName = ".okay/project"
  val LegacyDirName = ".okay-project"
  val DirNames: Vector[String] = Vector(DirName, LegacyDirName)
  val FileName = "journal.jsonl"
  val LockName = "journal.lock"

  /** The metadata directory of this root: the one holding a journal, else the default. */
  def dirName(root: Path): String =
    DirNames.find(d => Files.isRegularFile(root.resolve(d).resolve(FileName))).getOrElse(DirName)

  def dir(root: Path): Path = root.resolve(dirName(root))
  def file(root: Path): Path = dir(root).resolve(FileName)

  /** A stored document path that starts with a metadata directory name is
    * relative to the metadata directory, wherever it is now; this key is the
    * part after it, used to compare paths across a rename.
    */
  def docKey(stored: String): String =
    DirNames.collectFirst { case d if stored.startsWith(d + "/") => stored.drop(d.length + 1) }.getOrElse(stored)

  def docFile(root: Path, stored: String): Path =
    if DirNames.exists(d => stored.startsWith(d + "/")) then dir(root).resolve(docKey(stored)).normalize
    else Util.storedPath(root, stored)

  def findRoot(start: Path): Option[Path] =
    var current: Path = start.toAbsolutePath.normalize
    var found: Option[Path] = None
    while current != null && found.isEmpty do
      if Files.isRegularFile(file(current)) then found = Some(current)
      else current = current.getParent
    found

  def readLines(root: Path): Either[String, Vector[String]] =
    val f = file(root)
    if !Files.exists(f) then Left(s"no ${dirName(root)}/$FileName in $root")
    else
      try
        val text = new String(Files.readAllBytes(f), UTF_8)
        Right(text.split("\n", -1).toVector.filter(_.nonEmpty))
      catch case e: Exception => Left(s"cannot read journal: ${e.getMessage}")

  /** Reads the journal and verifies sequence numbers and the hash chain. */
  def parse(root: Path): Either[String, Journal] =
    readLines(root).flatMap { lines =>
      parseLines(lines).map(events => Journal(root, events, lines))
    }

  /** Reads and validates another journal file, for example a fork to merge. */
  def parseJournalFile(path: Path): Either[String, Vector[Event]] =
    readEventLines(path).flatMap(parseLines)

  private def readEventLines(path: Path): Either[String, Vector[String]] =
    if !Files.exists(path) then Left(s"no journal: $path")
    else
      try
        val text = new String(Files.readAllBytes(path), UTF_8)
        Right(text.split("\n", -1).toVector.filter(_.nonEmpty))
      catch case e: Exception => Left(s"cannot read journal: ${e.getMessage}")

  private[okayproject] def parseLines(lines: Vector[String]): Either[String, Vector[Event]] =
    val events = Vector.newBuilder[Event]
    var error: Option[String] = None
    var i = 0
    while i < lines.length && error.isEmpty do
      J.parse(lines(i)) match
        case Left(message) => error = Some(s"line ${i + 1}: invalid JSON: $message")
        case Right(json) =>
          Codec.eventFromJson(json) match
            case Left(message) => error = Some(s"line ${i + 1}: $message")
            case Right(event) =>
              if event.seq != i then
                error = Some(s"line ${i + 1}: expected seq $i, found ${event.seq}")
              else if i == 0 && event.prev.nonEmpty then
                error = Some("line 1: the first event must have an empty 'prev'")
              else if i > 0 && event.prev != Util.sha256Hex(lines(i - 1)) then
                error = Some(s"line ${i + 1}: broken hash chain")
              else events += event
      i += 1
    error.toLeft(events.result())

  /** Folds the journal, starting from the snapshot cache when it is valid. */
  def loadState(root: Path): Either[String, State] =
    parse(root).flatMap { journal =>
      Snapshot.read(root, journal) match
        case Some(base) =>
          Fold.foldFrom(base, journal.events.dropWhile(_.seq <= base.lastSeq)).left.map(_.render)
        case None => Fold.fold(journal.events).left.map(_.render)
    }

  def init(root: Path, name: String, actor: String, dirName: String = DirName): Either[String, Event] =
    DirNames.find(d => Files.exists(root.resolve(d).resolve(FileName))) match
      case Some(existing) => Left(s"already initialized: ${root.resolve(existing)}")
      case None =>
        try
          val target = root.resolve(dirName)
          Files.createDirectories(target)
          Files.createFile(target.resolve(FileName))
          append(root, actor, "project.init", J.obj("name" -> J.str(name)))
        catch case e: Exception => Left(s"cannot initialize: ${e.getMessage}")

  /** Appends one event. `validate` sees the fresh journal and the candidate
    * event while the lock is held, so a rejected event is never written.
    */
  def append(
      root: Path,
      actor: String,
      tpe: String,
      data: J,
      validate: (Vector[Event], Event) => Either[String, Unit] = (_, _) => Right(())
  ): Either[String, Event] =
    withLock(root) {
      parse(root).flatMap { journal =>
        val seq = journal.events.lastOption.map(_.seq + 1).getOrElse(0L)
        val prev = journal.lines.lastOption.map(Util.sha256Hex).getOrElse("")
        val event = Event(seq, Time.nowIso(), actor, tpe, data, prev)
        validate(journal.events, event).flatMap { _ =>
          val line = J.render(Codec.eventToJson(event))
          try
            Files.write(
              file(root),
              (line + "\n").getBytes(UTF_8),
              StandardOpenOption.CREATE,
              StandardOpenOption.APPEND
            )
            Right(event)
          catch case e: Exception => Left(s"cannot append to journal: ${e.getMessage}")
        }
      }
    }

  final case class MergeReport(
      origin: Int,
      localTail: Int,
      remoteTail: Int,
      merged: Int,
      duplicates: Int,
      seqCollisions: Int,
      order: String,
      backup: Option[String]
  )

  /** Combines a forked journal into this one.
    *
    * The shared prefix is kept once, the two tails follow it (ordered by their
    * first timestamp, so the result does not depend on which side is local),
    * exact duplicates are dropped and the sequence numbers and hash chain are
    * rebuilt. The merged history must fold, otherwise nothing is written.
    */
  def merge(root: Path, source: Path, dryRun: Boolean, actor: String): Either[String, MergeReport] =
    withLock(root) {
      parse(root).flatMap { local =>
        parseJournalFile(source).flatMap { remote =>
          mergeEvents(local.events, remote) match
            case Left(message) => Left(message)
            case Right((events, report)) =>
              if dryRun then Right(report)
              else
                Fold.fold(events).left.map(_.render).flatMap { state =>
                  val noteId = Util.unique("history-merge", state.allIds)
                  val note = (
                    Time.nowIso(),
                    actor,
                    "note.add",
                    J.obj(
                      "note" -> J.str(noteId),
                      "text" -> J.str(s"merged history from $source"),
                      "tags" -> J.arr(J.str("merge"))
                    )
                  )
                  val lines = renumber(events, Some(note))
                  try
                    val backup =
                      file(root).resolveSibling(s"$FileName.bak-${Time.nowIso().replace(":", "")}")
                    Files.copy(file(root), backup)
                    Files.write(file(root), (lines.mkString("\n") + "\n").getBytes(UTF_8))
                    Right(report.copy(backup = Some(backup.toString)))
                  catch case e: Exception => Left(s"cannot write merged journal: ${e.getMessage}")
                }
        }
      }
    }

  /** The git merge driver: merges the journal `theirs` into `ours` in place.
    * Same rules as `merge`, but no backup and no note: the result is what the
    * merge commit records.
    */
  def mergeFiles(ours: Path, theirs: Path): Either[String, MergeReport] =
    for
      local <- parseJournalFile(ours)
      remote <- parseJournalFile(theirs)
      merged <- mergeEvents(local, remote)
      report <-
        try
          Files.write(ours, (renumber(merged._1, None).mkString("\n") + "\n").getBytes(UTF_8))
          Right(merged._2)
        catch case e: Exception => Left(s"cannot write merged journal: ${e.getMessage}")
    yield report

  /** The pure part of a merge: shared prefix, ordered tails, deduplicated. */
  private[okayproject] def mergeEvents(
      local: Vector[Event],
      remote: Vector[Event]
  ): Either[String, (Vector[Event], MergeReport)] =
    var origin = 0
    while origin < local.length && origin < remote.length && local(origin).identity == remote(origin).identity do
      origin += 1
    if origin == 0 then Left("the journals do not share an origin: their first events differ")
    else
      val localTail = local.drop(origin)
      val remoteTail = remote.drop(origin)
      val (first, second, order) =
        if localTail.isEmpty && remoteTail.isEmpty then (Vector.empty[Event], Vector.empty[Event], "none")
        else if localTail.isEmpty then (remoteTail, Vector.empty[Event], "remote only")
        else if remoteTail.isEmpty then (localTail, Vector.empty[Event], "local only")
        else
          val l = localTail.head
          val r = remoteTail.head
          val localFirst = l.ts < r.ts || (l.ts == r.ts && l.identity < r.identity)
          if localFirst then (localTail, remoteTail, "local tail first")
          else (remoteTail, localTail, "remote tail first")
      val combined = first ++ second
      val seen = scala.collection.mutable.Set.empty[String]
      val unique = combined.filter(event => seen.add(event.identity))
      val merged = local.take(origin) ++ unique
      val localBySeq = localTail.map(event => event.seq -> event.identity).toMap
      val collisions = remoteTail.count(event => localBySeq.get(event.seq).exists(_ != event.identity))
      Fold.fold(merged) match
        case Left(error) => Left(s"merged history would be invalid: ${error.render}")
        case Right(_) =>
          val report = MergeReport(
            origin,
            localTail.length,
            remoteTail.length,
            merged.length,
            combined.length - unique.length,
            collisions,
            order,
            None
          )
          Right((merged, report))

  private def renumber(
      events: Vector[Event],
      extra: Option[(String, String, String, J)]
  ): Vector[String] =
    val lines = Vector.newBuilder[String]
    var prev = ""
    var seq = 0L
    events.foreach { event =>
      val line = J.render(Codec.eventToJson(Event(seq, event.ts, event.actor, event.tpe, event.data, prev)))
      lines += line
      prev = Util.sha256Hex(line)
      seq += 1
    }
    extra.foreach { case (ts, actor, tpe, data) =>
      lines += J.render(Codec.eventToJson(Event(seq, ts, actor, tpe, data, prev)))
    }
    lines.result()

  private def withLock[A](root: Path)(body: => Either[String, A]): Either[String, A] =
    Files.createDirectories(dir(root))
    val lock = dir(root).resolve(LockName)
    var acquired = false
    try
      var attempts = 0
      while !acquired && attempts < 200 do
        try
          Files.createFile(lock)
          acquired = true
        catch
          case _: FileAlreadyExistsException =>
            val age = System.currentTimeMillis() - Files.getLastModifiedTime(lock).toMillis
            if age > 30000L then Files.deleteIfExists(lock)
            else Thread.sleep(50L)
        attempts += 1
      if !acquired then Left(s"journal is locked (stale lock?): $lock")
      else body
    finally
      if acquired then Files.deleteIfExists(lock)
