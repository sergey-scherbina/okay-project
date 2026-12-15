package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

/** A cache of the folded state at some journal prefix.
  *
  * It is not history: it is derived, never an event, and can always be thrown
  * away and rebuilt. It is trusted only when it points at an existing line
  * whose hash still matches, and when replaying the tail from it gives the same
  * state as a full fold (`okay doctor` checks exactly that).
  */
object Snapshot:
  val FileName = "snapshot.json"
  val Version = 1L

  def file(root: Path): Path = Journal.dir(root).resolve(FileName)

  /** The cached state if it belongs to this exact journal prefix. */
  def read(root: Path, journal: Journal): Option[State] =
    if !Files.isRegularFile(file(root)) then None
    else
      try
        J.parse(new String(Files.readAllBytes(file(root)), UTF_8)).toOption.flatMap { json =>
          val seq = json.longField("seq")
          val version = json.longField("version")
          val lineHash = json.strField("lineHash")
          val stateJson = json.field("state")
          (seq, version, lineHash, stateJson) match
            case (Some(s), Some(v), Some(h), Some(sj))
                if v == Version && s >= 0 && s < journal.lines.length &&
                  h == Util.sha256Hex(journal.lines(s.toInt)) =>
              Codec
                .stateFromCacheJson(sj)
                .toOption
                .filter(state => state.lastSeq == s && state.eventCount == s + 1)
            case _ => None
        }
      catch case _: Exception => None

  def write(root: Path, journal: Journal, state: State): Either[String, Unit] =
    if state.lastSeq < 0 || state.lastSeq >= journal.lines.length then
      Left("nothing to snapshot: the state does not point into the journal")
    else
      val json = J.obj(
        "version" -> J.num(Version),
        "seq" -> J.num(state.lastSeq),
        "lineHash" -> J.str(Util.sha256Hex(journal.lines(state.lastSeq.toInt))),
        "state" -> Codec.stateToCacheJson(state)
      )
      try
        Files.write(file(root), (J.render(json) + "\n").getBytes(UTF_8))
        Right(())
      catch case e: Exception => Left(s"cannot write snapshot: ${e.getMessage}")

  def clear(root: Path): Boolean = Files.deleteIfExists(file(root))
