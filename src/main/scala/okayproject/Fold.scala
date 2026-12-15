package okayproject

/** Deterministic replay: events in order produce the current state.
  *
  * The fold is strict: an event that does not fit the state is an error, and
  * `okay doctor` reports exactly where. Commands validate before appending, so
  * a journal written through the CLI never contains such an event.
  */
object Fold:
  final case class FoldError(seq: Long, message: String):
    def render: String = s"event ${seq + 1}: $message"

  def fold(events: Vector[Event]): Either[FoldError, State] = foldFrom(State.Empty, events)

  /** Continues a fold from an already folded state (for example a snapshot). */
  def foldFrom(initial: State, events: Vector[Event]): Either[FoldError, State] =
    var state = initial
    var i = 0
    while i < events.length do
      val event = events(i)
      applyTo(state, event) match
        case Left(err) => return Left(err)
        case Right(next) =>
          state = next.copy(lastSeq = event.seq, eventCount = state.eventCount + 1)
      i += 1
    Right(state)

  private val singletonKinds = Set("backlog", "sprint", "context")

  def applyTo(state: State, event: Event): Either[FoldError, State] =
    def err(message: String): Left[FoldError, State] = Left(FoldError(event.seq, message))
    val data = event.data

    if state.eventCount == 0 && event.tpe != "project.init" then
      return err("the first event must be project.init")

    event.tpe match
      case "project.init" =>
        if state.eventCount != 0 then err("project.init must be the first event")
        else
          data.strField("name") match
            case Some(name) if name.nonEmpty => Right(state.copy(name = name, createdAt = event.ts))
            case _                          => err("project.init: missing 'name'")

      case "project.rename" =>
        data.strField("name") match
          case Some(name) if name.nonEmpty => Right(state.copy(name = name))
          case _                          => err("project.rename: missing 'name'")

      case "repo.add" =>
        (data.strField("repo"), data.strField("path")) match
          case (Some(id), Some(path)) if state.repos.contains(id) =>
            err(s"repo.add: repo '$id' already exists")
          case (Some(id), Some(path)) =>
            val repo = Repo(
              id,
              path,
              data.strField("kind").getOrElse("git"),
              data.strField("url"),
              data.strField("defaultBranch")
            )
            Right(state.copy(repos = state.repos + (id -> repo)))
          case _ => err("repo.add: requires 'repo' and 'path'")

      case "repo.remove" =>
        data.strField("repo") match
          case Some(id) if !state.repos.contains(id) => err(s"repo.remove: unknown repo '$id'")
          case Some(id) if state.worktrees.values.exists(_.repo == id) =>
            err(s"repo.remove: repo '$id' still has worktrees")
          case Some(id) => Right(state.copy(repos = state.repos - id))
          case None     => err("repo.remove: requires 'repo'")

      case "worktree.add" =>
        (
          data.strField("worktree"),
          data.strField("repo"),
          data.strField("path"),
          data.strField("branch")
        ) match
          case (Some(id), Some(repo), Some(path), Some(branch)) =>
            if state.worktrees.contains(id) then err(s"worktree.add: worktree '$id' already exists")
            else if !state.repos.contains(repo) then err(s"worktree.add: unknown repo '$repo'")
            else if state.worktrees.values.exists(_.path == path) then
              err(s"worktree.add: path '$path' already registered")
            else
              val wt = Worktree(id, repo, path, branch, data.strField("purpose"))
              Right(state.copy(worktrees = state.worktrees + (id -> wt)))
          case _ => err("worktree.add: requires 'worktree', 'repo', 'path' and 'branch'")

      case "worktree.retarget" =>
        (data.strField("worktree"), data.strField("branch")) match
          case (Some(id), Some(branch)) if !state.worktrees.contains(id) =>
            err(s"worktree.retarget: unknown worktree '$id'")
          case (Some(id), Some(branch)) =>
            Right(state.copy(worktrees = state.worktrees + (id -> state.worktrees(id).copy(branch = branch))))
          case _ => err("worktree.retarget: requires 'worktree' and 'branch'")

      case "worktree.remove" =>
        data.strField("worktree") match
          case Some(id) if !state.worktrees.contains(id) =>
            err(s"worktree.remove: unknown worktree '$id'")
          case Some(id) => Right(state.copy(worktrees = state.worktrees - id))
          case None     => err("worktree.remove: requires 'worktree'")

      case "task.open" =>
        (data.strField("task"), data.strField("title")) match
          case (Some(id), Some(title)) if state.tasks.contains(id) =>
            err(s"task.open: task '$id' already exists")
          case (Some(id), Some(title)) =>
            val worktree = data.strField("worktree")
            val parent = data.strField("parent")
            if worktree.exists(w => !state.worktrees.contains(w)) then
              err(s"task.open: unknown worktree '${worktree.get}'")
            else if parent.exists(t => !state.tasks.contains(t)) then
              err(s"task.open: unknown parent task '${parent.get}'")
            else
              val task = Task(id, title, worktree, parent, "open", None)
              Right(state.copy(tasks = state.tasks + (id -> task)))
          case _ => err("task.open: requires 'task' and 'title'")

      case "task.close" =>
        data.strField("task") match
          case Some(id) if !state.tasks.contains(id) => err(s"task.close: unknown task '$id'")
          case Some(id) if state.tasks(id).status != "open" =>
            err(s"task.close: task '$id' is already closed")
          case Some(id) =>
            val task =
              state.tasks(id).copy(status = "closed", outcome = data.strField("outcome"), claim = None)
            Right(state.copy(tasks = state.tasks + (id -> task)))
          case None => err("task.close: requires 'task'")

      case "task.claim" =>
        (data.strField("task"), data.strField("agent")) match
          case (Some(id), Some(agent)) =>
            state.tasks.get(id) match
              case None                            => err(s"task.claim: unknown task '$id'")
              case Some(t) if t.status != "open"   => err(s"task.claim: task '$id' is closed")
              case Some(t) =>
                val force = data.boolField("force").getOrElse(false)
                t.claim match
                  case Some(c) if c.agent == agent =>
                    err(s"task.claim: task '$id' is already claimed by '$agent'")
                  case Some(c) if !force && !c.staleAt(event.ts) =>
                    err(s"task.claim: task '$id' is claimed by '${c.agent}' (heartbeat ${c.heartbeat}); use force to take it over")
                  case _ =>
                    val claim = Claim(agent, event.ts, event.ts, None, data.strField("next"))
                    Right(state.copy(tasks = state.tasks + (id -> t.copy(claim = Some(claim)))))
          case _ => err("task.claim: requires 'task' and 'agent'")

      case "task.heartbeat" =>
        data.strField("task") match
          case None => err("task.heartbeat: requires 'task'")
          case Some(id) =>
            state.tasks.get(id).map(t => t -> t.claim) match
              case None                => err(s"task.heartbeat: unknown task '$id'")
              case Some((_, None))     => err(s"task.heartbeat: task '$id' is not claimed")
              case Some((t, Some(c))) =>
                data.strField("agent") match
                  case Some(agent) if agent != c.agent =>
                    err(s"task.heartbeat: task '$id' is claimed by '${c.agent}', not '$agent'")
                  case _ =>
                    val claim = c.copy(
                      heartbeat = event.ts,
                      progress = data.strField("progress").orElse(c.progress),
                      next = data.strField("next").orElse(c.next)
                    )
                    Right(state.copy(tasks = state.tasks + (id -> t.copy(claim = Some(claim)))))

      case "task.release" =>
        data.strField("task") match
          case None => err("task.release: requires 'task'")
          case Some(id) =>
            state.tasks.get(id) match
              case None                       => err(s"task.release: unknown task '$id'")
              case Some(t) if t.claim.isEmpty => err(s"task.release: task '$id' is not claimed")
              case Some(t) => Right(state.copy(tasks = state.tasks + (id -> t.copy(claim = None))))

      case "state.patch" =>
        data.field("patch") match
          case Some(patch: J.Obj) => Right(state.copy(facts = J.mergePatch(state.facts, patch)))
          case Some(_)            => err("state.patch: 'patch' must be a JSON object")
          case None               => err("state.patch: requires 'patch'")

      case "state.reset" => Right(state.copy(facts = J.Obj(Vector.empty)))

      case "session.start" =>
        (data.strField("session"), data.strField("agent")) match
          case (Some(id), Some(agent)) if state.sessions.contains(id) =>
            err(s"session.start: session '$id' already exists")
          case (Some(id), Some(agent)) =>
            val task = data.strField("task")
            if task.exists(t => !state.tasks.contains(t)) then
              err(s"session.start: unknown task '${task.get}'")
            else Right(state.copy(sessions = state.sessions + (id -> Session(id, agent, task, true, None))))
          case _ => err("session.start: requires 'session' and 'agent'")

      case "session.end" =>
        data.strField("session") match
          case Some(id) if !state.sessions.contains(id) =>
            err(s"session.end: unknown session '$id'")
          case Some(id) if !state.sessions(id).active =>
            err(s"session.end: session '$id' is already ended")
          case Some(id) =>
            val session = state.sessions(id).copy(active = false, summary = data.strField("summary"))
            Right(state.copy(sessions = state.sessions + (id -> session)))
          case None => err("session.end: requires 'session'")

      case "session.focus" =>
        data.strField("session") match
          case Some(id) if !state.sessions.contains(id) => err(s"session.focus: unknown session '$id'")
          case Some(id) if !state.sessions(id).active   => err(s"session.focus: session '$id' has ended")
          case Some(id) =>
            data.strField("task") match
              case Some(t) if !state.tasks.contains(t)          => err(s"session.focus: unknown task '$t'")
              case Some(t) if state.tasks(t).status != "open"   => err(s"session.focus: task '$t' is closed")
              case task =>
                Right(state.copy(sessions = state.sessions + (id -> state.sessions(id).copy(task = task))))
          case None => err("session.focus: requires 'session'")

      case "note.add" =>
        data.strField("note") match
          case Some(id) if state.notes.exists(_.id == id) =>
            err(s"note.add: note '$id' already exists")
          case Some(id) =>
            val text = data.strField("text").getOrElse("")
            val tags = data
              .arrField("tags")
              .getOrElse(Vector.empty)
              .collect { case J.Str(tag) => tag }
            Right(
              state.copy(notes = state.notes :+ Note(id, text, tags, data.strField("scope"), event.ts))
            )
          case None => err("note.add: requires 'note'")

      case "doc.put" =>
        data.strField("doc") match
          case None => err("doc.put: requires 'doc'")
          case Some(id) =>
            state.docs.get(id) match
              case Some(existing) if existing.status == "archived" =>
                err(s"doc.put: doc '$id' is archived")
              case Some(existing) =>
                val body = data.strField("body").getOrElse(existing.body)
                val title = data.strField("title").getOrElse(existing.title)
                val updated = existing.copy(body = body, title = title, updatedAt = event.ts)
                Right(state.copy(docs = state.docs + (id -> updated)))
              case None =>
                (data.strField("kind"), data.strField("title"), data.strField("path")) match
                  case (Some(kind), Some(title), Some(path)) =>
                    if state.docs.values.exists(d => Journal.docKey(d.path) == Journal.docKey(path) && d.status != "archived") then
                      err(s"doc.put: path '$path' is already used")
                    else if singletonKinds.contains(kind) &&
                      state.docs.values.exists(d => d.kind == kind && d.status != "archived")
                    then err(s"doc.put: a project has at most one active $kind document")
                    else
                      val doc = Doc(
                        id,
                        kind,
                        title,
                        path,
                        "open",
                        data.strField("body").getOrElse(""),
                        None,
                        event.ts,
                        event.ts
                      )
                      Right(state.copy(docs = state.docs + (id -> doc)))
                  case _ => err("doc.put: a new doc requires 'kind', 'title' and 'path'")

      case "doc.append" =>
        (data.strField("doc"), data.strField("text")) match
          case (Some(id), Some(text)) =>
            state.docs.get(id) match
              case None                                   => err(s"doc.append: unknown doc '$id'")
              case Some(doc) if doc.status == "archived" => err(s"doc.append: doc '$id' is archived")
              case Some(doc) =>
                val body = if doc.body.isEmpty then text else s"${doc.body}\n\n$text"
                Right(state.copy(docs = state.docs + (id -> doc.copy(body = body, updatedAt = event.ts))))
          case _ => err("doc.append: requires 'doc' and 'text'")

      case "doc.close" =>
        data.strField("doc") match
          case Some(id) if !state.docs.contains(id) => err(s"doc.close: unknown doc '$id'")
          case Some(id) if state.docs(id).status == "closed" =>
            err(s"doc.close: doc '$id' is already closed")
          case Some(id) if state.docs(id).status == "archived" =>
            err(s"doc.close: doc '$id' is archived")
          case Some(id) =>
            val closed = state.docs(id).copy(
              status = "closed",
              outcome = data.strField("outcome"),
              updatedAt = event.ts
            )
            Right(state.copy(docs = state.docs + (id -> closed)))
          case None => err("doc.close: requires 'doc'")

      case "doc.reopen" =>
        data.strField("doc") match
          case Some(id) if !state.docs.contains(id) => err(s"doc.reopen: unknown doc '$id'")
          case Some(id) if state.docs(id).status == "open" =>
            err(s"doc.reopen: doc '$id' is already open")
          case Some(id) if state.docs(id).status == "archived" =>
            err(s"doc.reopen: doc '$id' is archived and cannot be reopened")
          case Some(id) =>
            val reopened = state.docs(id).copy(status = "open", outcome = None, updatedAt = event.ts)
            Right(state.copy(docs = state.docs + (id -> reopened)))
          case None => err("doc.reopen: requires 'doc'")

      case "doc.archive" =>
        data.strField("doc") match
          case Some(id) if !state.docs.contains(id) => err(s"doc.archive: unknown doc '$id'")
          case Some(id) if state.docs(id).status == "archived" =>
            err(s"doc.archive: doc '$id' is already archived")
          case Some(id) =>
            val archived = state.docs(id).copy(status = "archived", updatedAt = event.ts)
            Right(state.copy(docs = state.docs + (id -> archived)))
          case None => err("doc.archive: requires 'doc'")

      case other => err(s"unknown event type '$other'")
