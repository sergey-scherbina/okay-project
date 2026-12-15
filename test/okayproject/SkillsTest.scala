package okayproject

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Paths}

class SkillsTest extends munit.FunSuite:
  test("embedded skills match skills/ (run scripts/embed-skills.sh)") {
    val dir = Paths.get("skills")
    val onDisk = Files.list(dir).toArray.toVector.map(_.asInstanceOf[java.nio.file.Path])
      .filter(p => Files.isRegularFile(p.resolve("SKILL.md")))
      .map(p => s"${p.getFileName}/SKILL.md" -> new String(Files.readAllBytes(p.resolve("SKILL.md")), UTF_8))
      .sortBy(_._1)
    assertEquals(Skills.files.sortBy(_._1), onDisk)
  }
