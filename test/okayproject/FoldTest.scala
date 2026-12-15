package okayproject

class FoldTest extends munit.FunSuite:
  private def ev(seq: Long, tpe: String, data: J): Event =
    Event(seq, "2026-01-01T00:00:00Z", "test", tpe, data, "")

  private val init = ev(0, "project.init", J.obj("name" -> J.str("demo")))

  test("replays a full project") {
    val events = Vector(
      init,
      ev(1, "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("../api"))),
      ev(
        2,
        "worktree.add",
        J.obj(
          "worktree" -> J.str("w1"),
          "repo" -> J.str("api"),
          "path" -> J.str("../wt"),
          "branch" -> J.str("feature/x")
        )
      ),
      ev(3, "task.open", J.obj("task" -> J.str("t1"), "title" -> J.str("Fix"), "worktree" -> J.str("w1"))),
      ev(4, "task.close", J.obj("task" -> J.str("t1"), "outcome" -> J.str("done")))
    )
    val state = Fold.fold(events).toOption.get
    assertEquals(state.name, "demo")
    assertEquals(state.repos("api").path, "../api")
    assertEquals(state.worktrees("w1").branch, "feature/x")
    assertEquals(state.tasks("t1").status, "closed")
    assertEquals(state.tasks("t1").outcome, Some("done"))
    assertEquals(state.eventCount, 5L)
    assertEquals(state.lastSeq, 4L)
  }

  test("the first event must be project.init") {
    val events = Vector(ev(0, "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("."))))
    assert(Fold.fold(events).isLeft)
  }

  test("duplicate ids are rejected") {
    val events = Vector(
      init,
      ev(1, "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("a"))),
      ev(2, "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("b")))
    )
    assert(Fold.fold(events).isLeft)
  }

  test("unknown event types are rejected") {
    assert(Fold.fold(Vector(init, ev(1, "mystery.event", J.obj()))).isLeft)
  }

  test("a repo with worktrees cannot be removed") {
    val events = Vector(
      init,
      ev(1, "repo.add", J.obj("repo" -> J.str("api"), "path" -> J.str("a"))),
      ev(
        2,
        "worktree.add",
        J.obj("worktree" -> J.str("w1"), "repo" -> J.str("api"), "path" -> J.str("wt"), "branch" -> J.str("b"))
      ),
      ev(3, "repo.remove", J.obj("repo" -> J.str("api")))
    )
    assert(Fold.fold(events).isLeft)
  }

  test("tasks and sessions close exactly once") {
    val events = Vector(
      init,
      ev(1, "task.open", J.obj("task" -> J.str("t1"), "title" -> J.str("T"))),
      ev(2, "task.close", J.obj("task" -> J.str("t1"))),
      ev(3, "task.close", J.obj("task" -> J.str("t1")))
    )
    assert(Fold.fold(events).isLeft)
  }
