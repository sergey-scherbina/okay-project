package okayproject

/** JSON Schema (draft 2020-12) for one line of the journal.
  *
  * This object is the single source of truth; `okay schema --write` generates
  * `schema/journal.schema.json` from it.
  */
object Schema:
  val eventTypes: Vector[String] = Vector(
    "project.init",
    "project.rename",
    "repo.add",
    "repo.remove",
    "worktree.add",
    "worktree.retarget",
    "worktree.remove",
    "task.open",
    "task.close",
    "task.claim",
    "task.heartbeat",
    "task.release",
    "session.start",
    "session.end",
    "session.focus",
    "note.add",
    "doc.put",
    "doc.append",
    "doc.close",
    "doc.reopen",
    "doc.archive",
    "state.patch",
    "state.reset"
  )

  private def string: J = J.obj("type" -> J.str("string"))

  private def identifier: J = J.obj("type" -> J.str("string"), "minLength" -> J.num(1))

  private def ref(name: String): J = J.obj("$ref" -> J.str("#/$defs/" + name))

  private def objectOf(required: Vector[String], properties: (String, J)*): J =
    J.obj(
      "type" -> J.str("object"),
      "required" -> J.Arr(required.map(J.str)),
      "additionalProperties" -> J.bool(false),
      "properties" -> J.Obj(properties.toVector)
    )

  private val dataDefs: Vector[(String, J)] = Vector(
    "project.init" -> objectOf(Vector("name"), "name" -> identifier),
    "project.rename" -> objectOf(Vector("name"), "name" -> identifier),
    "repo.add" -> objectOf(
      Vector("repo", "path"),
      "repo" -> identifier,
      "path" -> identifier,
      "kind" -> J.obj("enum" -> J.arr(J.str("git"), J.str("dir"))),
      "url" -> string,
      "defaultBranch" -> string
    ),
    "repo.remove" -> objectOf(Vector("repo"), "repo" -> identifier),
    "worktree.add" -> objectOf(
      Vector("worktree", "repo", "path", "branch"),
      "worktree" -> identifier,
      "repo" -> identifier,
      "path" -> identifier,
      "branch" -> identifier,
      "purpose" -> string
    ),
    "worktree.retarget" -> objectOf(
      Vector("worktree", "branch"),
      "worktree" -> identifier,
      "branch" -> identifier
    ),
    "worktree.remove" -> objectOf(Vector("worktree"), "worktree" -> identifier),
    "task.open" -> objectOf(
      Vector("task", "title"),
      "task" -> identifier,
      "title" -> identifier,
      "worktree" -> identifier,
      "parent" -> identifier
    ),
    "task.close" -> objectOf(Vector("task"), "task" -> identifier, "outcome" -> string),
    "task.claim" -> objectOf(
      Vector("task", "agent"),
      "task" -> identifier,
      "agent" -> identifier,
      "force" -> J.obj("type" -> J.str("boolean")),
      "next" -> string
    ),
    "task.heartbeat" -> objectOf(
      Vector("task"),
      "task" -> identifier,
      "agent" -> identifier,
      "progress" -> string,
      "next" -> string
    ),
    "task.release" -> objectOf(Vector("task"), "task" -> identifier, "reason" -> string),
    "session.start" -> objectOf(
      Vector("session", "agent"),
      "session" -> identifier,
      "agent" -> identifier,
      "task" -> identifier
    ),
    "session.end" -> objectOf(Vector("session"), "session" -> identifier, "summary" -> string),
    "session.focus" -> objectOf(Vector("session"), "session" -> identifier, "task" -> identifier),
    "note.add" -> objectOf(
      Vector("note", "text"),
      "note" -> identifier,
      "text" -> string,
      "tags" -> J.obj("type" -> J.str("array"), "items" -> string),
      "scope" -> string
    ),
    "doc.put" -> objectOf(
      Vector("doc"),
      "doc" -> identifier,
      "kind" -> J.obj(
        "enum" -> J.arr(
          J.str("issue"),
          J.str("spec"),
          J.str("backlog"),
          J.str("sprint"),
          J.str("context"),
          J.str("chat"),
          J.str("bug"),
          J.str("task-context")
        )
      ),
      "title" -> string,
      "path" -> string,
      "body" -> string
    ),
    "doc.append" -> objectOf(Vector("doc", "text"), "doc" -> identifier, "text" -> string),
    "doc.close" -> objectOf(Vector("doc"), "doc" -> identifier, "outcome" -> string),
    "doc.reopen" -> objectOf(Vector("doc"), "doc" -> identifier),
    "doc.archive" -> objectOf(Vector("doc"), "doc" -> identifier),
    "state.patch" -> objectOf(Vector("patch"), "patch" -> J.obj("type" -> J.str("object"))),
    "state.reset" -> objectOf(Vector())
  )

  def document: J =
    J.obj(
      "$schema" -> J.str("https://json-schema.org/draft/2020-12/schema"),
      "$id" -> J.str("https://okay-project.dev/schema/journal.schema.json"),
      "title" -> J.str("okay-project journal event"),
      "description" -> J.str("One event line of .okay/project/journal.jsonl."),
      "type" -> J.str("object"),
      "required" -> J.arr(
        J.str("seq"),
        J.str("ts"),
        J.str("actor"),
        J.str("type"),
        J.str("data"),
        J.str("prev")
      ),
      "additionalProperties" -> J.bool(false),
      "properties" -> J.obj(
        "seq" -> J.obj("type" -> J.str("integer"), "minimum" -> J.num(0)),
        "ts" -> J.obj(
          "type" -> J.str("string"),
          "description" -> J.str("UTC time, ISO-8601 with second precision")
        ),
        "actor" -> string,
        "type" -> J.obj("enum" -> J.Arr(eventTypes.map(J.str))),
        "data" -> J.obj("type" -> J.str("object")),
        "prev" -> J.obj(
          "type" -> J.str("string"),
          "description" -> J.str("SHA-256 of the previous raw line, empty for the first event")
        )
      ),
      "oneOf" -> J.Arr(eventTypes.map { eventType =>
        J.obj(
          "required" -> J.arr(J.str("type")),
          "properties" -> J.obj(
            "type" -> J.obj("const" -> J.str(eventType)),
            "data" -> ref(eventType)
          )
        )
      }),
      "$defs" -> J.Obj(dataDefs)
    )
