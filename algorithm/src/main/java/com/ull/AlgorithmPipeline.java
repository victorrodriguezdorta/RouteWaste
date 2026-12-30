package com.ull;

import com.ull.algorithm.Algorithm;
import com.ull.domain.DeliveryPlanningProblem;
import com.ull.domain.DeliveryPlanningSolution;
import com.ull.io.DeliveryPlanningProblemJsonFileSupplier;
import com.ull.io.DeliveryPlanningSolutionToJson;
import org.json.JSONObject;

/**
 * Parses a planning problem, solves it and serializes the solution.
 *
 * <p>Shared by the command-line entry point ({@link Main}, one process per execution) and the
 * RabbitMQ worker ({@code com.ull.worker}, one long-lived process that solves many problems), so
 * both produce exactly the same output. The output includes an {@code executionMetrics} object
 * with the time (ms) spent parsing, solving and serializing; callers may add their own entries.
 */
public final class AlgorithmPipeline {

  /** Key of the timing object added to the algorithm output. */
  public static final String FIELD_EXECUTION_METRICS = "executionMetrics";
  /** Time spent parsing the problem JSON into the algorithm domain. */
  public static final String FIELD_PARSE_MILLIS = "parseMillis";
  /** Time spent in clusterization, greedy routing and monitoring. */
  public static final String FIELD_SOLVE_MILLIS = "solveMillis";
  /** Time spent converting the solution into JSON. */
  public static final String FIELD_SERIALIZE_MILLIS = "serializeMillis";

  private static final long NANOS_PER_MILLI = 1_000_000L;
  private static final String BYTE_ORDER_MARK = "\uFEFF";
  private static final int BYTE_ORDER_MARK_LENGTH = 1;
  private static final String PROBLEM_NOT_DEFINED = "The planning problem JSON is not defined";
  private static final String PARSE_PROBLEM_FAILED = "Could not parse the planning problem";
  private static final String UTILITY_CLASS_INSTANTIATION =
      "This is a utility class and cannot be instantiated.";

  /**
   * Prevents instantiation of this utility class.
   */
  private AlgorithmPipeline() {
    throw new UnsupportedOperationException(UTILITY_CLASS_INSTANTIATION);
  }

  /**
   * Solves the planning problem described by the given JSON.
   *
   * @param problemJson planning problem as sent by the back-end (a leading UTF-8 byte order mark,
   *                    as saved by some Windows editors, is ignored)
   * @return solution JSON with an {@code executionMetrics} object
   * @throws IllegalArgumentException when the JSON is empty
   * @throws RuntimeException when the problem cannot be parsed or solved
   */
  public static JSONObject solve(String problemJson) {
    if (problemJson == null || problemJson.isBlank()) {
      throw new IllegalArgumentException(PROBLEM_NOT_DEFINED);
    }
    long parseStart = System.nanoTime();
    String json = problemJson.startsWith(BYTE_ORDER_MARK)
        ? problemJson.substring(BYTE_ORDER_MARK_LENGTH)
        : problemJson;
    JSONObject jsonInstance = new JSONObject(json);
    DeliveryPlanningProblem problem =
        new DeliveryPlanningProblemJsonFileSupplier()
            .get(jsonInstance)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException(PARSE_PROBLEM_FAILED));
    long parseMillis = elapsedMillis(parseStart);
    long solveStart = System.nanoTime();
    DeliveryPlanningSolution solution = new Algorithm(problem).run();
    long solveMillis = elapsedMillis(solveStart);
    long serializeStart = System.nanoTime();
    JSONObject output = new DeliveryPlanningSolutionToJson().apply(solution);
    long serializeMillis = elapsedMillis(serializeStart);
    output.put(FIELD_EXECUTION_METRICS, new JSONObject()
        .put(FIELD_PARSE_MILLIS, parseMillis)
        .put(FIELD_SOLVE_MILLIS, solveMillis)
        .put(FIELD_SERIALIZE_MILLIS, serializeMillis));
    return output;
  }

  /**
   * Returns the milliseconds elapsed since the given {@link System#nanoTime()} value.
   *
   * @param startNanos start time in nanoseconds
   * @return elapsed milliseconds
   */
  static long elapsedMillis(long startNanos) {
    return (System.nanoTime() - startNanos) / NANOS_PER_MILLI;
  }
}
