package com.trax.eco.scoring;

import java.util.List;
import java.util.Map;

public record EvaluationResult(
    Double score,
    String status, // "P" or "F"
    String scoreExpr,
    String passExpr,
    List<String> failReasons,
    Map<String, Object> variables,
    String customer,
    String allowedPoints
) {}
