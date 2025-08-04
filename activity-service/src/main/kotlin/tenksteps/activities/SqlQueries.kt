package tenksteps.activities

object SqlQueries {

  val insertStepEvent = """
    INSERT INTO stepevent VALUES($1, $2, current_timestamp, $3)
  """.trimIndent()

  val stepsCountForToday = """
    SELECT current_timestamp, coalesce(sum(steps_count), 0)
    FROM stepevent
    WHERE device_id = $1
    AND date_trunc('day', sync_timestamp) = date_trunc('day', current_timestamp)
  """.trimIndent()

  val totalStepsCount = """
    SELECT sum(steps_count)
    FROM stepevent
    WHERE device_id = $1
  """.trimIndent()

  val monthlyStepsCount = """
    SELECT sum(steps_count) FROM stepevent WHERE
    device_id = $1 AND date_trunc('month', sync_timestamp) = $2::timestamp
  """.trimIndent()

  val dailyStepsCount = """
    SELECT sum(steps_count)
    FROM stepevent
    WHERE device_id = $1
    AND date_trunc('day', sync_timestamp) = $2::timestamp
  """.trimIndent()

  val rankingLast24hours = """
    SELECT device_id, SUM(steps_count) AS steps
    FROM stepevent
    WHERE now() - sync_timestamp <= (interval '24 hours')
    GROUP BY device_id
    ORDER BY steps DESC
  """.trimIndent()
}
