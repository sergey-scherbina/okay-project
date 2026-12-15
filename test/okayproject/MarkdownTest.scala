package okayproject

class MarkdownTest extends munit.FunSuite:
  test("render then parse round trips the body and frontmatter") {
    val body = "# Title\n\nsome text\n- item"
    val rendered = Markdown.render(Vector("id" -> "x", "title" -> "T: with colon"), body)
    val parsed = Markdown.parse(rendered)
    assertEquals(parsed.get("title"), Some("T: with colon"))
    assertEquals(Markdown.cleanBody(parsed.body), body)
  }

  test("text without frontmatter is all body") {
    val parsed = Markdown.parse("# hi\nbody")
    assertEquals(parsed.frontmatter, Vector.empty)
    assertEquals(parsed.body, "# hi\nbody")
  }

  test("an unterminated frontmatter is treated as body") {
    val parsed = Markdown.parse("---\nid: x\nno end")
    assertEquals(parsed.frontmatter, Vector.empty)
  }

  test("first heading") {
    assertEquals(Markdown.firstHeading("intro\n# Hi there\nmore"), Some("Hi there"))
    assertEquals(Markdown.firstHeading("no heading"), None)
  }

  test("cleanBody normalizes line endings and edges") {
    assertEquals(Markdown.cleanBody("\n\na\r\nb\n\n"), "a\nb")
  }
