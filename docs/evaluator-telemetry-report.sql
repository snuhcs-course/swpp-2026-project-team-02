-- Evaluator diagnostics report over the GA4 BigQuery export.
--
-- Replace PROJECT.DATASET with the linked export dataset (for example `my-project.analytics_123456789`),
-- then run with query parameters, for example:
--   bq query --use_legacy_sql=false --parameter=start_date::20261204 --parameter=end_date::20261210 \
--     --parameter='qa_instances:ARRAY<STRING>:["<app_instance_id>"]' < docs/evaluator-telemetry-report.sql
--
--   @start_date, @end_date   inclusive event dates as YYYYMMDD
--   @qa_instances            app instance IDs (user_pseudo_id) of QA and verification installs; they
--                            are reported as is_qa = TRUE whatever the event date is
--
-- A date present as both a daily and an intraday table is counted from the daily table only.
-- The export carries the version name (app_version) but not the version code, so separate two builds
-- of one version name by the event_ts window or the instance list recorded in the candidate register.
-- Rows with source = NULL come from builds before source labels existed and stay unattributed.
-- Counts are events, not attempts: nothing joins an attempt's start, stages and result.
WITH daily AS (
  SELECT * FROM `PROJECT.DATASET.events_*`
  WHERE REGEXP_CONTAINS(_TABLE_SUFFIX, r'^[0-9]{8}$') AND _TABLE_SUFFIX BETWEEN @start_date AND @end_date
),
intraday AS (
  -- The same wildcard reaches events_intraday_YYYYMMDD when it exists, so a daily-only export still works.
  SELECT * FROM `PROJECT.DATASET.events_*`
  WHERE STARTS_WITH(_TABLE_SUFFIX, 'intraday_') AND SUBSTR(_TABLE_SUFFIX, 10) BETWEEN @start_date AND @end_date
    AND SUBSTR(_TABLE_SUFFIX, 10) NOT IN (SELECT DISTINCT event_date FROM daily)
),
exported AS (
  SELECT * FROM daily
  UNION ALL
  SELECT * FROM intraday
),
events AS (
  SELECT
    event_date,
    TIMESTAMP_MICROS(event_timestamp) AS event_ts,
    event_name,
    stream_id,
    app_info.version AS app_version,
    user_pseudo_id IN UNNEST(@qa_instances) AS is_qa,
    user_pseudo_id,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'phase') AS phase,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'task') AS task,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'source') AS source,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'stage') AS stage,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'outcome') AS outcome,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'operation') AS operation,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'result') AS result,
    (SELECT value.string_value FROM UNNEST(event_params) WHERE key = 'reason') AS reason,
    (SELECT value.int_value FROM UNNEST(event_params) WHERE key = 'elapsed_ms') AS elapsed_ms
  FROM exported
  WHERE event_name IN ('lp_task_start', 'lp_task_result', 'lp_adjustment_stage', 'lp_request_result')
),
counted AS (
  -- Exposures, searches and review decisions of the adjustment journeys.
  SELECT 'stage' AS metric, CONCAT(task, ' ', stage, '/', outcome) AS label, app_version, stream_id, phase, is_qa, source,
    COUNT(*) AS events, COUNT(DISTINCT user_pseudo_id) AS instances,
    CAST(NULL AS INT64) AS p50_ms, CAST(NULL AS INT64) AS p90_ms
  FROM events WHERE event_name = 'lp_adjustment_stage'
  GROUP BY label, app_version, stream_id, phase, is_qa, source
  UNION ALL
  -- Attempts started per task.
  SELECT 'start', task, app_version, stream_id, phase, is_qa, source,
    COUNT(*), COUNT(DISTINCT user_pseudo_id), NULL, NULL
  FROM events WHERE event_name = 'lp_task_start'
  GROUP BY task, app_version, stream_id, phase, is_qa, source
  UNION ALL
  -- Terminal results per task, with the elapsed time from the start of the attempt.
  SELECT 'result', CONCAT(task, ' ', result, IFNULL(CONCAT('/', reason), '')), app_version, stream_id, phase, is_qa, source,
    COUNT(*), COUNT(DISTINCT user_pseudo_id),
    APPROX_QUANTILES(elapsed_ms, 100)[OFFSET(50)], APPROX_QUANTILES(elapsed_ms, 100)[OFFSET(90)]
  FROM events WHERE event_name = 'lp_task_result'
  GROUP BY task, result, reason, app_version, stream_id, phase, is_qa, source
  UNION ALL
  -- Timed requests per operation: the sample count is events, and latency covers every outcome.
  SELECT 'request', CONCAT(operation, ' ', outcome), app_version, stream_id, phase, is_qa, source,
    COUNT(*), COUNT(DISTINCT user_pseudo_id),
    APPROX_QUANTILES(elapsed_ms, 100)[OFFSET(50)], APPROX_QUANTILES(elapsed_ms, 100)[OFFSET(90)]
  FROM events WHERE event_name = 'lp_request_result'
  GROUP BY operation, outcome, app_version, stream_id, phase, is_qa, source
)
SELECT * FROM counted
ORDER BY is_qa, app_version, phase, metric, label, source;
