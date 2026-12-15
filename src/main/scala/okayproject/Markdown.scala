package okayproject

/** Reading and writing the markdown documents of a project.
  *
  * A document file is a frontmatter block (tool-owned metadata) followed by
  * the free-form body. The body is what the history stores per version.
  */
object Markdown:
  final case class Parsed(frontmatter: Vector[(String, String)], body: String):
    def get(key: String): Option[String] =
      frontmatter.reverseIterator.collectFirst { case (k, v) if k == key => v }

  def parse(text: String): Parsed =
    val normalized = text.replace("\r\n", "\n")
    if !normalized.startsWith("---\n") then Parsed(Vector.empty, normalized)
    else
      val after = normalized.drop(4)
      val end = after.indexOf("\n---")
      if end < 0 then Parsed(Vector.empty, normalized)
      else
        val fields = after
          .take(end)
          .split("\n", -1)
          .toVector
          .filter(_.nonEmpty)
          .flatMap { line =>
            val idx = line.indexOf(':')
            if idx <= 0 then None else Some(line.take(idx).trim -> line.drop(idx + 1).trim)
          }
        Parsed(fields, after.drop(end + 4))

  def render(frontmatter: Vector[(String, String)], body: String): String =
    val header = frontmatter.map { case (k, v) => s"$k: $v" }.mkString("---\n", "\n", "\n---\n")
    header + "\n" + cleanBody(body) + "\n"

  /** Canonical body: LF line endings, no leading or trailing blank lines. */
  def cleanBody(body: String): String =
    val normalized = body.replace("\r\n", "\n")
    normalized.dropWhile(_ == '\n').reverse.dropWhile(_ == '\n').reverse

  def firstHeading(body: String): Option[String] =
    body
      .split("\n", -1)
      .iterator
      .map(_.trim)
      .find(line => line.startsWith("# "))
      .map(_.drop(2).trim)
      .filter(_.nonEmpty)
