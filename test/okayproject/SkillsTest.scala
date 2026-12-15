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

  test("embedded commands match commands/ (run scripts/embed-skills.sh)") {
    val onDisk = Files.list(Paths.get("commands")).toArray.toVector.map(_.asInstanceOf[java.nio.file.Path])
      .filter(_.getFileName.toString.endsWith(".md"))
      .map(p => p.getFileName.toString -> new String(Files.readAllBytes(p), UTF_8))
      .sortBy(_._1)
    assertEquals(Skills.commands.sortBy(_._1), onDisk)
  }

  test("embedded subagents match agents/ (run scripts/embed-skills.sh)") {
    val dir = Paths.get("agents")
    val onDisk = Files.list(dir).toArray.toVector.map(_.asInstanceOf[java.nio.file.Path])
      .filter(_.getFileName.toString.endsWith(".md"))
      .map(p => p.getFileName.toString -> new String(Files.readAllBytes(p), UTF_8))
      .sortBy(_._1)
    assertEquals(Skills.agents.sortBy(_._1), onDisk)
  }
