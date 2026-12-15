package okayproject

/** UTC timestamps without java.time, so the code behaves the same on the JVM
  * and on Scala Native.
  */
object Time:
  def nowIso(): String = isoFromEpochSeconds(System.currentTimeMillis() / 1000L)

  def isoFromEpochSeconds(epoch: Long): String =
    val days = Math.floorDiv(epoch, 86400L)
    val secondOfDay = Math.floorMod(epoch, 86400L)
    val (year, month, day) = civilFromDays(days)
    val hour = (secondOfDay / 3600).toInt
    val minute = ((secondOfDay % 3600) / 60).toInt
    val second = (secondOfDay % 60).toInt
    f"$year%04d-$month%02d-$day%02dT$hour%02d:$minute%02d:$second%02dZ"

  /** Howard Hinnant's days-from-civil inverse. */
  private def civilFromDays(days: Long): (Long, Int, Int) =
    val z = days + 719468L
    val era = Math.floorDiv(z, 146097L)
    val doe = z - era * 146097L
    val yoe = (doe - doe / 1460L + doe / 36524L - doe / 146096L) / 365L
    val yearOfEra = yoe + era * 400L
    val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
    val mp = (5L * doy + 2L) / 153L
    val day = (doy - (153L * mp + 2L) / 5L + 1L).toInt
    val month = (mp + (if mp < 10L then 3L else -9L)).toInt
    val year = yearOfEra + (if month <= 2 then 1L else 0L)
    (year, month, day)
