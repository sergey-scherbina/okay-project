package okayproject

class ChecklistTest extends munit.FunSuite:
  private val known = Set("a", "b", "c")

  test("parses items and resolves known refs") {
    val items = Checklist.parse("# List\n\n- [ ] a  Alpha\n- [x] b Beta\n- [ ] plain text", known)
    assertEquals(items.size, 3)
    assertEquals(items(0).ref, Some("a"))
    assertEquals(items(0).text, "Alpha")
    assert(!items(0).checked)
    assert(items(1).checked)
    assertEquals(items(1).ref, Some("b"))
    assertEquals(items(1).text, "Beta")
    assertEquals(items(2).ref, None)
    assertEquals(items(2).text, "plain text")
  }

  test("adds at the end of the list") {
    val body = "# List\n\n- [ ] a  Alpha\n"
    val updated = Markdown.cleanBody(Checklist.add(body, "c", "Gamma", known))
    assertEquals(updated, "# List\n\n- [ ] a  Alpha\n- [ ] c  Gamma")
  }

  test("adds to an empty body") {
    assertEquals(Checklist.add("", "a", "Alpha", known), "- [ ] a  Alpha")
  }

  test("does not add the same ref twice") {
    val body = "- [ ] a  Alpha"
    assertEquals(Checklist.add(body, "a", "Other", known), body)
  }

  test("checks and unchecks") {
    val body = "- [ ] a  Alpha\n- [ ] b  Beta"
    val checked = Checklist.setChecked(body, "b", true, known).toOption.get
    assertEquals(checked, "- [ ] a  Alpha\n- [x] b  Beta")
    val unchecked = Checklist.setChecked(checked, "b", false, known).toOption.get
    assertEquals(unchecked, body)
  }

  test("a missing ref fails") {
    assert(Checklist.setChecked("- [ ] a  Alpha", "b", true, known).isLeft)
    assert(Checklist.remove("- [ ] a  Alpha", "b", known).isLeft)
  }

  test("removes an item") {
    val body = "- [ ] a  Alpha\n- [x] b  Beta\n- [ ] c  Gamma"
    assertEquals(Checklist.remove(body, "b", known).toOption.get, "- [ ] a  Alpha\n- [ ] c  Gamma")
  }
