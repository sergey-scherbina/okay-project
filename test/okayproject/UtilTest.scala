package okayproject

class UtilTest extends munit.FunSuite:
  test("slug keeps letters and digits, collapses everything else") {
    assertEquals(Util.slug("Fix: login / logout!"), "fix-login-logout")
    assertEquals(Util.slug("  "), "x")
    assertEquals(Util.slug("feature/x"), "feature-x")
  }

  test("slug keeps non-ascii letters") {
    assertEquals(Util.slug("Починить вход"), "починить-вход")
  }

  test("slug truncates at a boundary") {
    assertEquals(Util.slug("abcdef", 3), "abc")
  }

  test("unique appends a counter") {
    assertEquals(Util.unique("a", Set.empty), "a")
    assertEquals(Util.unique("a", Set("a")), "a-2")
    assertEquals(Util.unique("a", Set("a", "a-2")), "a-3")
  }

  test("sha256 is stable") {
    assertEquals(
      Util.sha256Hex("abc"),
      "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    )
  }
