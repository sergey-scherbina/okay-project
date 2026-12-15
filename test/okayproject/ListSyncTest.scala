package okayproject

class ListSyncTest extends munit.FunSuite:
  private def doc(id: String, kind: String, body: String): Doc =
    Doc(id, kind, id, s".okay-project/$id.md", "open", body, None, "t", "t")

  private val known = Set("issue-a", "issue-b", "backlog", "sprint")

  test("checks an unchecked item") {
    val list = doc("backlog", "backlog", "- [ ] issue-a  A\n- [ ] issue-b  B")
    val updates = ListSync.updates(Vector(list), known, "issue-a", checked = true)
    assertEquals(updates.size, 1)
    assertEquals(updates.head.body, "- [x] issue-a  A\n- [ ] issue-b  B")
  }

  test("nothing to do when already in the wanted state") {
    val list = doc("backlog", "backlog", "- [x] issue-a  A")
    assertEquals(ListSync.updates(Vector(list), known, "issue-a", checked = true), Vector.empty)
  }

  test("unchecks on reopen") {
    val list = doc("backlog", "backlog", "- [x] issue-a  A")
    val updates = ListSync.updates(Vector(list), known, "issue-a", checked = false)
    assertEquals(updates.head.body, "- [ ] issue-a  A")
  }

  test("a document that is not listed is untouched") {
    val list = doc("backlog", "backlog", "- [ ] issue-b  B")
    assertEquals(ListSync.updates(Vector(list), known, "issue-a", checked = true), Vector.empty)
  }

  test("backlog and sprint are updated independently") {
    val backlog = doc("backlog", "backlog", "- [ ] issue-a  A")
    val sprint = doc("sprint", "sprint", "- [ ] issue-a  A")
    val updates = ListSync.updates(Vector(backlog, sprint), known, "issue-a", checked = true)
    assertEquals(updates.map(_.list.kind).toSet, Set("backlog", "sprint"))
    assert(updates.forall(_.body.contains("[x] issue-a")))
  }
