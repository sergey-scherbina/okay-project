package okayproject

/** JSON encoding of the history and of derived state. */
object Codec:
  def eventToJson(e: Event): J =
    J.obj(
      "seq" -> J.num(e.seq),
      "ts" -> J.str(e.ts),
      "actor" -> J.str(e.actor),
      "type" -> J.str(e.tpe),
      "data" -> e.data,
      "prev" -> J.str(e.prev)
    )

  def eventFromJson(j: J): Either[String, Event] =
    for
      seq <- j.longField("seq").toRight("event: missing 'seq'")
      ts <- j.strField("ts").toRight("event: missing 'ts'")
      actor <- j.strField("actor").toRight("event: missing 'actor'")
      tpe <- j.strField("type").toRight("event: missing 'type'")
      data <- j.field("data").toRight("event: missing 'data'")
      prev <- j.strField("prev").toRight("event: missing 'prev'")
    yield Event(seq, ts, actor, tpe, data, prev)

  def stateToJson(st: State, live: Option[J] = None): J =
    val base = Vector(
      "project" -> J.str(st.name),
      "createdAt" -> J.str(st.createdAt),
      "history" -> J.obj(
        "events" -> J.num(st.eventCount),
        "lastSeq" -> J.num(st.lastSeq)
      ),
      "repos" -> J.Arr(st.repos.values.toVector.sortBy(_.id).map(repoToJson)),
      "worktrees" -> J.Arr(st.worktrees.values.toVector.sortBy(_.id).map(worktreeToJson)),
      "tasks" -> J.Arr(st.tasks.values.toVector.sortBy(_.id).map(taskToJson)),
      "sessions" -> J.Arr(st.sessions.values.toVector.sortBy(_.id).map(sessionToJson)),
      "notes" -> J.Arr(st.notes.map(noteToJson)),
      "docs" -> J.Arr(st.docs.values.toVector.sortBy(_.id).map(docToJson(_))),
      "facts" -> st.facts
    )
    J.Obj(base ++ live.map(l => "live" -> l))

  def repoToJson(r: Repo): J =
    J.Obj(
      Vector(
        "id" -> J.str(r.id),
        "path" -> J.str(r.path),
        "kind" -> J.str(r.kind)
      ) ++ r.url.map(u => "url" -> J.str(u)) ++ r.defaultBranch.map(b => "defaultBranch" -> J.str(b))
    )

  def worktreeToJson(w: Worktree): J =
    J.Obj(
      Vector(
        "id" -> J.str(w.id),
        "repo" -> J.str(w.repo),
        "path" -> J.str(w.path),
        "branch" -> J.str(w.branch)
      ) ++ w.purpose.map(p => "purpose" -> J.str(p))
    )

  def taskToJson(t: Task): J =
    J.Obj(
      Vector(
        "id" -> J.str(t.id),
        "title" -> J.str(t.title),
        "status" -> J.str(t.status)
      ) ++ t.worktree.map(w => "worktree" -> J.str(w))
        ++ t.parent.map(p => "parent" -> J.str(p))
        ++ t.outcome.map(o => "outcome" -> J.str(o))
        ++ t.claim.map(c => "claim" -> claimToJson(c))
    )

  def claimToJson(c: Claim): J =
    J.obj(
      "agent" -> J.str(c.agent),
      "since" -> J.str(c.since),
      "heartbeat" -> J.str(c.heartbeat),
      "progress" -> c.progress.map(J.str).getOrElse(J.Null),
      "next" -> c.next.map(J.str).getOrElse(J.Null)
    )

  private def claimFromJson(j: J): Either[String, Claim] =
    for
      agent <- requiredStr(j, "agent")
      since <- requiredStr(j, "since")
      heartbeat <- requiredStr(j, "heartbeat")
    yield Claim(agent, since, heartbeat, optStr(j, "progress"), optStr(j, "next"))

  def sessionToJson(s: Session): J =
    J.Obj(
      Vector(
        "id" -> J.str(s.id),
        "agent" -> J.str(s.agent),
        "active" -> J.bool(s.active)
      ) ++ s.task.map(t => "task" -> J.str(t))
        ++ s.summary.map(x => "summary" -> J.str(x))
    )

  def noteToJson(n: Note): J =
    J.Obj(
      Vector(
        "id" -> J.str(n.id),
        "text" -> J.str(n.text),
        "ts" -> J.str(n.ts),
        "tags" -> J.Arr(n.tags.map(J.str))
      ) ++ n.scope.map(s => "scope" -> J.str(s))
    )

  def docToJson(d: Doc, withBody: Boolean = false): J =
    J.Obj(
      Vector(
        "id" -> J.str(d.id),
        "kind" -> J.str(d.kind),
        "title" -> J.str(d.title),
        "path" -> J.str(d.path),
        "status" -> J.str(d.status),
        "createdAt" -> J.str(d.createdAt),
        "updatedAt" -> J.str(d.updatedAt)
      ) ++ d.outcome.map(o => "outcome" -> J.str(o))
        ++ (if withBody then Vector("body" -> J.str(d.body)) else Vector.empty)
    )

  // -------------------------------------------------------- snapshot codec

  /** Full state, bodies included: what a snapshot cache stores. */
  def stateToCacheJson(st: State): J =
    J.obj(
      "name" -> J.str(st.name),
      "createdAt" -> J.str(st.createdAt),
      "lastSeq" -> J.num(st.lastSeq),
      "eventCount" -> J.num(st.eventCount),
      "repos" -> J.Arr(st.repos.values.toVector.sortBy(_.id).map(repoToCacheJson)),
      "worktrees" -> J.Arr(st.worktrees.values.toVector.sortBy(_.id).map(worktreeToCacheJson)),
      "tasks" -> J.Arr(st.tasks.values.toVector.sortBy(_.id).map(taskToCacheJson)),
      "sessions" -> J.Arr(st.sessions.values.toVector.sortBy(_.id).map(sessionToCacheJson)),
      "notes" -> J.Arr(st.notes.map(noteToCacheJson)),
      "docs" -> J.Arr(st.docs.values.toVector.sortBy(_.id).map(docToCacheJson)),
      "facts" -> st.facts
    )

  def stateFromCacheJson(j: J): Either[String, State] =
    for
      name <- requiredStr(j, "name")
      createdAt <- requiredStr(j, "createdAt")
      lastSeq <- requiredLong(j, "lastSeq")
      eventCount <- requiredLong(j, "eventCount")
      repos <- items(j, "repos")(repoFromCacheJson).map(_.map(r => r.id -> r).toMap)
      worktrees <- items(j, "worktrees")(worktreeFromCacheJson).map(_.map(w => w.id -> w).toMap)
      tasks <- items(j, "tasks")(taskFromCacheJson).map(_.map(t => t.id -> t).toMap)
      sessions <- items(j, "sessions")(sessionFromCacheJson).map(_.map(s => s.id -> s).toMap)
      notes <- items(j, "notes")(noteFromCacheJson)
      docs <- items(j, "docs")(docFromCacheJson).map(_.map(d => d.id -> d).toMap)
      facts <- j.field("facts").collect { case o: J.Obj => o }.toRight("missing object 'facts'")
    yield State(name, createdAt, repos, worktrees, tasks, sessions, notes, docs, lastSeq, eventCount, facts)

  private def repoToCacheJson(r: Repo): J =
    J.obj(
      "id" -> J.str(r.id),
      "path" -> J.str(r.path),
      "kind" -> J.str(r.kind),
      "url" -> r.url.map(J.str).getOrElse(J.Null),
      "defaultBranch" -> r.defaultBranch.map(J.str).getOrElse(J.Null)
    )

  private def repoFromCacheJson(j: J): Either[String, Repo] =
    for
      id <- requiredStr(j, "id")
      path <- requiredStr(j, "path")
      kind <- requiredStr(j, "kind")
    yield Repo(id, path, kind, optStr(j, "url"), optStr(j, "defaultBranch"))

  private def worktreeToCacheJson(w: Worktree): J =
    J.obj(
      "id" -> J.str(w.id),
      "repo" -> J.str(w.repo),
      "path" -> J.str(w.path),
      "branch" -> J.str(w.branch),
      "purpose" -> w.purpose.map(J.str).getOrElse(J.Null)
    )

  private def worktreeFromCacheJson(j: J): Either[String, Worktree] =
    for
      id <- requiredStr(j, "id")
      repo <- requiredStr(j, "repo")
      path <- requiredStr(j, "path")
      branch <- requiredStr(j, "branch")
    yield Worktree(id, repo, path, branch, optStr(j, "purpose"))

  private def taskToCacheJson(t: Task): J =
    J.obj(
      "id" -> J.str(t.id),
      "title" -> J.str(t.title),
      "worktree" -> t.worktree.map(J.str).getOrElse(J.Null),
      "parent" -> t.parent.map(J.str).getOrElse(J.Null),
      "status" -> J.str(t.status),
      "outcome" -> t.outcome.map(J.str).getOrElse(J.Null),
      "claim" -> t.claim.map(claimToJson).getOrElse(J.Null)
    )

  private def taskFromCacheJson(j: J): Either[String, Task] =
    for
      id <- requiredStr(j, "id")
      title <- requiredStr(j, "title")
      status <- requiredStr(j, "status")
      claim <- j.field("claim") match
        case Some(c: J.Obj) => claimFromJson(c).map(Some(_))
        case _              => Right(None)
    yield Task(id, title, optStr(j, "worktree"), optStr(j, "parent"), status, optStr(j, "outcome"), claim)

  private def sessionToCacheJson(s: Session): J =
    J.obj(
      "id" -> J.str(s.id),
      "agent" -> J.str(s.agent),
      "task" -> s.task.map(J.str).getOrElse(J.Null),
      "active" -> J.bool(s.active),
      "summary" -> s.summary.map(J.str).getOrElse(J.Null)
    )

  private def sessionFromCacheJson(j: J): Either[String, Session] =
    for
      id <- requiredStr(j, "id")
      agent <- requiredStr(j, "agent")
      active <- requiredBool(j, "active")
    yield Session(id, agent, optStr(j, "task"), active, optStr(j, "summary"))

  private def noteToCacheJson(n: Note): J =
    J.obj(
      "id" -> J.str(n.id),
      "text" -> J.str(n.text),
      "tags" -> J.Arr(n.tags.map(J.str)),
      "scope" -> n.scope.map(J.str).getOrElse(J.Null),
      "ts" -> J.str(n.ts)
    )

  private def noteFromCacheJson(j: J): Either[String, Note] =
    for
      id <- requiredStr(j, "id")
      text <- requiredStr(j, "text")
      ts <- requiredStr(j, "ts")
      tags = j.arrField("tags").map(_.collect { case J.Str(t) => t }).getOrElse(Vector.empty)
    yield Note(id, text, tags, optStr(j, "scope"), ts)

  private def docToCacheJson(d: Doc): J =
    J.obj(
      "id" -> J.str(d.id),
      "kind" -> J.str(d.kind),
      "title" -> J.str(d.title),
      "path" -> J.str(d.path),
      "status" -> J.str(d.status),
      "body" -> J.str(d.body),
      "outcome" -> d.outcome.map(J.str).getOrElse(J.Null),
      "createdAt" -> J.str(d.createdAt),
      "updatedAt" -> J.str(d.updatedAt)
    )

  private def docFromCacheJson(j: J): Either[String, Doc] =
    for
      id <- requiredStr(j, "id")
      kind <- requiredStr(j, "kind")
      title <- requiredStr(j, "title")
      path <- requiredStr(j, "path")
      status <- requiredStr(j, "status")
      body <- requiredStr(j, "body")
      createdAt <- requiredStr(j, "createdAt")
      updatedAt <- requiredStr(j, "updatedAt")
    yield Doc(id, kind, title, path, status, body, optStr(j, "outcome"), createdAt, updatedAt)

  private def requiredStr(j: J, key: String): Either[String, String] =
    j.strField(key).toRight(s"missing '$key'")

  private def optStr(j: J, key: String): Option[String] =
    j.field(key).collect { case J.Str(value) => value }

  private def requiredLong(j: J, key: String): Either[String, Long] =
    j.longField(key).toRight(s"missing '$key'")

  private def requiredBool(j: J, key: String): Either[String, Boolean] =
    j.boolField(key).toRight(s"missing '$key'")

  private def items[A](j: J, key: String)(decode: J => Either[String, A]): Either[String, Vector[A]] =
    j.arrField(key).toRight(s"missing array '$key'").flatMap { raw =>
      val out = Vector.newBuilder[A]
      var error: Option[String] = None
      raw.foreach { item =>
        if error.isEmpty then
          decode(item) match
            case Left(message) => error = Some(message)
            case Right(value)  => out += value
      }
      error.toLeft(out.result())
    }
