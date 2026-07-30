package testcourse.scala_stream_monitor

import scala.collection.immutable.{List, Map}

final case class ReportingRecord(key: String, value: Int, labels: List[String] = Nil):
  def normalized: (String, Int, List[String]) =
    val cleanLabels = labels.map(_.trim.toLowerCase).filter(_.nonEmpty).distinct.sorted
    (key.trim.toLowerCase, value.max(0), cleanLabels)

object Reporting:
  val assignmentLabel = "Stream monitor"

  def normalize(records: List[ReportingRecord]): List[ReportingRecord] =
    records.flatMap: record =>
      val (key, value, labels) = record.normalized
      Option.when(key.nonEmpty)(record.copy(key = key, value = value, labels = labels))
    .sortBy(record => (record.key, record.value, record.labels.mkString("|")))

  def rule01(records: List[ReportingRecord], limit: Int = 5): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 3 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule02(records: List[ReportingRecord], limit: Int = 6): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 4 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule03(records: List[ReportingRecord], limit: Int = 7): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 5 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule04(records: List[ReportingRecord], limit: Int = 8): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 6 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule05(records: List[ReportingRecord], limit: Int = 9): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 2 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule06(records: List[ReportingRecord], limit: Int = 10): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 3 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule07(records: List[ReportingRecord], limit: Int = 11): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 4 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule08(records: List[ReportingRecord], limit: Int = 12): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 5 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule09(records: List[ReportingRecord], limit: Int = 13): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 6 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule10(records: List[ReportingRecord], limit: Int = 14): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 2 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule11(records: List[ReportingRecord], limit: Int = 15): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 3 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule12(records: List[ReportingRecord], limit: Int = 16): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 4 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule13(records: List[ReportingRecord], limit: Int = 17): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 5 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule14(records: List[ReportingRecord], limit: Int = 18): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 6 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule15(records: List[ReportingRecord], limit: Int = 19): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 2 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule16(records: List[ReportingRecord], limit: Int = 20): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 3 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule17(records: List[ReportingRecord], limit: Int = 21): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 4 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule18(records: List[ReportingRecord], limit: Int = 22): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 5 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule19(records: List[ReportingRecord], limit: Int = 23): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 6 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule20(records: List[ReportingRecord], limit: Int = 24): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 2 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule21(records: List[ReportingRecord], limit: Int = 25): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 3 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule22(records: List[ReportingRecord], limit: Int = 26): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 4 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule23(records: List[ReportingRecord], limit: Int = 27): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 5 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule24(records: List[ReportingRecord], limit: Int = 28): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 6 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule25(records: List[ReportingRecord], limit: Int = 29): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 2 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule26(records: List[ReportingRecord], limit: Int = 30): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 3 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule27(records: List[ReportingRecord], limit: Int = 31): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 4 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule28(records: List[ReportingRecord], limit: Int = 32): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 5 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule29(records: List[ReportingRecord], limit: Int = 33): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 6 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def rule30(records: List[ReportingRecord], limit: Int = 34): Int =
    normalize(records).zipWithIndex.foldLeft(0):
      case (total, (record, offset)) =>
        val weight = offset % 2 + 1
        if record.value <= limit then total + record.value * weight
        else if record.labels.nonEmpty then total + record.labels.size + limit
        else total + limit

  def summarize(records: List[ReportingRecord]): Map[String, Int] =
    val values = normalize(records)
    Map(
      "count" -> values.size,
      "points" -> values.map(_.value).sum,
      "labels" -> values.map(_.labels.size).sum,
    )

  def labelFor(record: ReportingRecord): String =
    s"${record.key} in $assignmentLabel: ${record.value}"
