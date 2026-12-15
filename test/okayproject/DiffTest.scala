package okayproject

class DiffTest extends munit.FunSuite:
  test("identical text has no diff") {
    assertEquals(Diff.lines("a\nb", "a\nb").filter(_.kind != ' '), Vector.empty)
    assertEquals(Diff.unified("a\nb", "a\nb", "old", "new"), "")
  }

  test("counts added and removed lines") {
    assertEquals(Diff.stats("a\nb\nc", "a\nB\nc\nd"), (2, 1))
  }

  test("a change keeps surrounding context") {
    val before = (1 to 10).map(i => s"line $i").mkString("\n")
    val after = before.replace("line 5", "line five")
    val out = Diff.unified(before, after, "old", "new")
    assert(out.contains("--- old"))
    assert(out.contains("+++ new"))
    assert(out.contains("-line 5"))
    assert(out.contains("+line five"))
    assert(out.contains(" line 4"))
    assert(out.contains(" line 6"))
    assert(out.contains("@@ "))
  }

  test("an insertion") {
    val out = Diff.unified("a\nc", "a\nb\nc", "x", "y")
    assert(out.contains("+b"))
    assert(out.contains(" a"))
    assert(out.contains(" c"))
  }

  test("empty to text") {
    assert(Diff.unified("", "hello", "none", "now").contains("+hello"))
  }
