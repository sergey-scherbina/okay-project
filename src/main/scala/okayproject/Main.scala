package okayproject

import java.nio.file.Paths

object Main:
  def main(args: Array[String]): Unit =
    val cwd = Paths.get("").toAbsolutePath.normalize
    val code = Cli.run(args.toVector, cwd)
    if code != 0 then System.exit(code)
