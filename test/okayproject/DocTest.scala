package okayproject

class DocTest extends munit.FunSuite:
  private def ev(seq: Long, tpe: String, data: J): Event =
    Event(seq, "2026-01-01T00:00:00Z", "test", tpe, data, "")

  private val init = ev(0, "project.init", J.obj("name" -> J.str("demo")))

  private def put(seq: Long, id: String, kind: String, title: String, path: String, body: String = ""): Event =
    ev(
      seq,
      "doc.put",
      J.obj(
        "doc" -> J.str(id),
        "kind" -> J.str(kind),
        "title" -> J.str(title),
        "path" -> J.str(path),
        "body" -> J.str(body)
      )
    )

  test("a doc is created, edited and closed") {
    val events = Vector(
      init,
      put(1, "d1", "issue", "Fix", "issues/d1.md", "first"),
      ev(2, "doc.put", J.obj("doc" -> J.str("d1"), "body" -> J.str("second"), "title" -> J.str("Fix it"))),
      ev(3, "doc.close", J.obj("doc" -> J.str("d1"), "outcome" -> J.str("done")))
    )
    val doc = Fold.fold(events).toOption.get.docs("d1")
    assertEquals(doc.body, "second")
    assertEquals(doc.title, "Fix it")
    assertEquals(doc.status, "closed")
    assertEquals(doc.outcome, Some("done"))
  }

  test("at most one active backlog") {
    val events = Vector(
      init,
      put(1, "backlog", "backlog", "B", "backlog.md"),
      put(2, "backlog-2", "backlog", "B2", "backlog-2.md")
    )
    assert(Fold.fold(events).isLeft)
  }

  test("a new backlog is allowed once the old one is archived") {
    val events = Vector(
      init,
      put(1, "backlog", "backlog", "B", "backlog.md"),
      ev(2, "doc.archive", J.obj("doc" -> J.str("backlog"))),
      put(3, "backlog-2", "backlog", "B2", "backlog-2.md")
    )
    assert(Fold.fold(events).isRight)
  }

  test("doc paths are unique") {
    val events = Vector(
      init,
      put(1, "a", "issue", "A", "issues/x.md"),
      put(2, "b", "issue", "B", "issues/x.md")
    )
    assert(Fold.fold(events).isLeft)
  }

  test("an archived doc is frozen") {
    val events = Vector(
      init,
      put(1, "a", "spec", "A", "specs/a.md"),
      ev(2, "doc.archive", J.obj("doc" -> J.str("a"))),
      ev(3, "doc.put", J.obj("doc" -> J.str("a"), "body" -> J.str("new")))
    )
    assert(Fold.fold(events).isLeft)
  }

  test("closing twice is rejected") {
    val events = Vector(
      init,
      put(1, "a", "issue", "A", "issues/a.md"),
      ev(2, "doc.close", J.obj("doc" -> J.str("a"))),
      ev(3, "doc.close", J.obj("doc" -> J.str("a")))
    )
    assert(Fold.fold(events).isLeft)
  }

  test("at most one active context") {
    val events = Vector(
      init,
      put(1, "context", "context", "Context", "context.md"),
      put(2, "context-2", "context", "Context 2", "context-2.md")
    )
    assert(Fold.fold(events).isLeft)
  }

  test("many chats are allowed") {
    val events = Vector(
      init,
      put(1, "chat-a", "chat", "Session A", "chats/a.md"),
      put(2, "chat-b", "chat", "Session B", "chats/b.md")
    )
    assert(Fold.fold(events).isRight)
  }

  test("an archived document's path can be reused") {
    val events = Vector(
      init,
      put(1, "a", "spec", "A", "specs/x.md"),
      ev(2, "doc.archive", J.obj("doc" -> J.str("a"))),
      put(3, "b", "spec", "B", "specs/x.md")
    )
    assert(Fold.fold(events).isRight)
  }

  test("a closed doc can be reopened") {
    val events = Vector(
      init,
      put(1, "a", "issue", "A", "issues/a.md"),
      ev(2, "doc.close", J.obj("doc" -> J.str("a"), "outcome" -> J.str("done"))),
      ev(3, "doc.reopen", J.obj("doc" -> J.str("a")))
    )
    val doc = Fold.fold(events).toOption.get.docs("a")
    assertEquals(doc.status, "open")
    assertEquals(doc.outcome, None)
  }

  test("an archived doc cannot be reopened") {
    val events = Vector(
      init,
      put(1, "a", "spec", "A", "specs/a.md"),
      ev(2, "doc.archive", J.obj("doc" -> J.str("a"))),
      ev(3, "doc.reopen", J.obj("doc" -> J.str("a")))
    )
    assert(Fold.fold(events).isLeft)
  }

  test("doc.append adds a paragraph without restating the body") {
    val events = Vector(
      init,
      put(1, "c", "chat", "C", "chats/c.md"),
      ev(2, "doc.append", J.obj("doc" -> J.str("c"), "text" -> J.str("one"))),
      ev(3, "doc.append", J.obj("doc" -> J.str("c"), "text" -> J.str("two")))
    )
    assertEquals(Fold.fold(events).toOption.get.docs("c").body, "one\n\ntwo")
    assert(Fold.fold(Vector(init, ev(1, "doc.append", J.obj("doc" -> J.str("x"), "text" -> J.str("t"))))).isLeft)
  }
