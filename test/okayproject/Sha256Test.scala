package okayproject

import java.nio.charset.StandardCharsets.UTF_8

class Sha256Test extends munit.FunSuite:
  private def hex(s: String): String =
    Sha256.digest(s.getBytes(UTF_8)).map(b => f"${b & 0xff}%02x").mkString

  test("empty input") {
    assertEquals(hex(""), "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
  }

  test("abc") {
    assertEquals(hex("abc"), "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
  }

  test("the quick brown fox") {
    assertEquals(
      hex("The quick brown fox jumps over the lazy dog"),
      "d7a8fbb307d7809469ca9abcb0082e4f8d5651e46d3cdb762d02d0bf37c9e592"
    )
  }

  test("multi-block input (more than 64 bytes)") {
    assertEquals(
      hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"),
      "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1"
    )
  }
