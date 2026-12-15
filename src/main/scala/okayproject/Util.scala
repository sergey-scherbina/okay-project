package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Path

object Util:
  /** Stable, readable id fragment: lowercase alphanumerics, single dashes. */
  def slug(value: String, max: Int = 40): String =
    val sb = new StringBuilder
    var lastDash = false
    value.toLowerCase.foreach { c =>
      if c.isLetterOrDigit || c > 127 then
        sb.append(c)
        lastDash = false
      else if !lastDash then
        sb.append('-')
        lastDash = true
    }
    val trimmed = sb.toString.stripSuffix("-")
    val cut = if trimmed.length > max then trimmed.take(max).stripSuffix("-") else trimmed
    if cut.isEmpty then "x" else cut

  /** `base`, or `base-2`, `base-3`... whichever is free. */
  def unique(base: String, taken: Set[String]): String =
    if !taken(base) then base
    else
      var i = 2
      while taken(s"$base-$i") do i += 1
      s"$base-$i"

  def sha256Hex(value: String): String =
    val bytes = Sha256.digest(value.getBytes(UTF_8))
    val sb = new StringBuilder(bytes.length * 2)
    bytes.foreach { b =>
      val v = b & 0xff
      if v < 16 then sb.append('0')
      sb.append(Integer.toHexString(v))
    }
    sb.toString

  /** Relative to the project root when inside it, absolute otherwise. */
  def relPath(root: Path, path: Path): String =
    val r = root.toAbsolutePath.normalize
    val p = path.toAbsolutePath.normalize
    if p.startsWith(r) then r.relativize(p).toString else p.toString

  def storedPath(root: Path, value: String): Path =
    val p = java.nio.file.Paths.get(value)
    if p.isAbsolute then p.normalize else root.resolve(p).normalize
