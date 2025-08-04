package tenksteps.activities

import io.vertx.core.AbstractVerticle
import io.vertx.core.json.JsonArray
import io.vertx.core.json.JsonObject
import io.vertx.ext.web.Router
import io.vertx.ext.web.RoutingContext
import org.slf4j.LoggerFactory
import io.vertx.sqlclient.Pool
import io.vertx.sqlclient.PoolOptions
import io.vertx.pgclient.PgConnectOptions
import io.vertx.sqlclient.Row
import io.vertx.sqlclient.RowSet
import io.vertx.sqlclient.Tuple
import java.time.LocalDateTime

class ActivityApiVerticle : AbstractVerticle() {

  companion object {
    const val HTTP_PORT = 3001
  }

  private val logger = LoggerFactory.getLogger(ActivityApiVerticle::class.java)

  // CHANGE: Vertx 5 doesn't have io.vertx.pgclient.PgPool class
  private lateinit var pgPool : Pool

  override fun start() {
    pgPool = Pool.pool(vertx, PgConfig.pgConnectOpts(), PoolOptions())

    val router = Router.router(vertx)
    router.get("/:deviceId/total").handler(::totalSteps)
    router.get("/:deviceId/:year/:month").handler(::stepsOnMonth)
    router.get("/:deviceId/:year/:month/:day").handler(::stepsOnDay)
    router.get("/ranking-last-24-hours").handler(::ranking)

    vertx.createHttpServer()
      .requestHandler(router)
      .listen(HTTP_PORT)
  }

  private fun totalSteps(ctx : RoutingContext) {
    val deviceId = ctx.pathParam("deviceId")
    val params = Tuple.of(deviceId)
    pgPool
      .preparedQuery(SqlQueries.totalStepsCount)
      .execute(params)
      .onSuccess { rows ->
        val row = rows.firstOrNull()
        if (row != null) sendCount(ctx, row) else send404(ctx)
      }
      .onFailure { handleError(ctx, it) }
  }

  private fun ranking(ctx: RoutingContext) {
    pgPool.preparedQuery(SqlQueries.rankingLast24hours)
      .execute()
      .onSuccess { rows -> sendRanking(ctx, rows) }
      .onFailure { handleError(ctx, it) }
  }

  private fun sendRanking(ctx: RoutingContext, rows: RowSet<Row>) {
    val data = JsonArray()
    for(row in rows) {
      data.add(
        JsonObject()
          .put("deviceId", row.getValue("device_id"))
          .put("stepsCount", row.getValue("steps"))
      )
    }
    ctx.response()
      .putHeader("Content-Type", "application/json")
      .end(data.encode())
  }

  private fun sendCount(ctx: RoutingContext, row: Row) {
    val count = row.getInteger(0)
    if(count != null) {
      val payload = JsonObject().put("count", count)
      ctx.response()
        .putHeader("Content-Type", "application/json")
        .end(payload.encode())
    } else (send404(ctx))
  }

  private fun send404(ctx: RoutingContext) {
    ctx.response().setStatusCode(404).end()
  }

  private fun handleError(ctx: RoutingContext, err: Throwable) {
    logger.error("Woops!", err)
    ctx.response().setStatusCode(500).end()
  }

  private fun stepsOnMonth(ctx: RoutingContext) {
    try {
      val deviceId = ctx.pathParam("deviceId")
      val year = ctx.pathParam("year").toInt()
      val month = ctx.pathParam("month").toInt()

      val date = LocalDateTime.of(year, month, 1, 0, 0)
      val params = Tuple.of(deviceId, date)

      pgPool.preparedQuery(SqlQueries.monthlyStepsCount)
        .execute(params)
        .onSuccess { rows ->
          val row = rows.firstOrNull()
          if (row != null) sendCount(ctx, row) else send404(ctx)
        }
        .onFailure { handleError(ctx, it) }
    } catch (e : Exception) {
      sendBadRequest(ctx)
    }
  }

  private fun stepsOnDay(ctx: RoutingContext) {
    try{
      val deviceId = ctx.pathParam("deviceId")
      val year = ctx.pathParam("year").toInt()
      val month = ctx.pathParam("month").toInt()
      val day = ctx.pathParam("day").toInt()

      val date = LocalDateTime.of(year, month, day, 0, 0)
      val params = Tuple.of(deviceId, date)

      pgPool.preparedQuery(SqlQueries.dailyStepsCount)
        .execute(params)
        .onSuccess { rows ->
          val row = rows.firstOrNull()
          if (row != null) sendCount(ctx, row) else send404(ctx)
        }
        .onFailure { handleError(ctx, it) }
    } catch(e : Exception) { sendBadRequest(ctx) }
  }

  private fun sendBadRequest(ctx: RoutingContext) {
    ctx.response().setStatusCode(400).end()
  }
}
