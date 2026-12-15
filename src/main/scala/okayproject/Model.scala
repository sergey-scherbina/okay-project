package okayproject

/** One immutable entry of the project history. */
final case class Event(
    seq: Long,
    ts: String,
    actor: String,
    tpe: String,
    data: J,
    prev: String
):
  def id: String = f"evt-${seq + 1}%04d"

  /** Content identity, independent of position and of the hash chain. */
  def identity: String =
    Util.sha256Hex(
      J.render(
        J.obj(
          "ts" -> J.str(ts),
          "actor" -> J.str(actor),
          "type" -> J.str(tpe),
          "data" -> data
        )
      )
    )

final case class Repo(
    id: String,
    path: String,
    kind: String,
    url: Option[String],
    defaultBranch: Option[String]
)

final case class Worktree(
    id: String,
    repo: String,
    path: String,
    branch: String,
    purpose: Option[String]
)

/** Who works on a task right now. `heartbeat` is the time of the last sign of
  * life; a claim older than `Claim.StaleSeconds` may be taken over.
  */
final case class Claim(
    agent: String,
    since: String,
    heartbeat: String,
    progress: Option[String],
    next: Option[String]
):
  def staleAt(now: String): Boolean =
    (Time.epochFromIso(now), Time.epochFromIso(heartbeat)) match
      case (Some(n), Some(h)) => n - h > Claim.StaleSeconds
      case _                  => true

object Claim:
  val StaleSeconds: Long = 45L * 60L

final case class Task(
    id: String,
    title: String,
    worktree: Option[String],
    parent: Option[String],
    status: String,
    outcome: Option[String],
    claim: Option[Claim] = None
)

final case class Session(
    id: String,
    agent: String,
    task: Option[String],
    active: Boolean,
    summary: Option[String]
)

final case class Note(
    id: String,
    text: String,
    tags: Vector[String],
    scope: Option[String],
    ts: String
)

/** A markdown-backed project document (backlog, sprint, issue, spec).
  *
  * The file on disk is a view; `body` is the latest version recorded in the
  * history. Frontmatter is rendered from these fields and is tool-owned.
  */
final case class Doc(
    id: String,
    kind: String,
    title: String,
    path: String,
    status: String,
    body: String,
    outcome: Option[String],
    createdAt: String,
    updatedAt: String
)

/** Current state of the project: the fold of every event in the journal. */
final case class State(
    name: String,
    createdAt: String,
    repos: Map[String, Repo],
    worktrees: Map[String, Worktree],
    tasks: Map[String, Task],
    sessions: Map[String, Session],
    notes: Vector[Note],
    docs: Map[String, Doc],
    lastSeq: Long,
    eventCount: Long,
    facts: J = J.Obj(Vector.empty)
):
  def worktreesOf(repo: String): Vector[Worktree] =
    worktrees.values.filter(_.repo == repo).toVector.sortBy(_.id)

  def openTasks: Vector[Task] =
    tasks.values.filter(_.status == "open").toVector.sortBy(_.id)

  def claimedTasks: Vector[Task] =
    tasks.values.filter(_.claim.nonEmpty).toVector.sortBy(_.id)

  def activeSessions: Vector[Session] =
    sessions.values.filter(_.active).toVector.sortBy(_.id)

  def allIds: Set[String] =
    repos.keySet ++ worktrees.keySet ++ tasks.keySet ++ sessions.keySet ++
      notes.map(_.id).toSet ++ docs.keySet

object State:
  val Empty: State =
    State(
      "",
      "",
      Map.empty,
      Map.empty,
      Map.empty,
      Map.empty,
      Vector.empty,
      Map.empty,
      -1L,
      0L
    )
