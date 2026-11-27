package com.elsaidi.TalebSaidi.platform.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure domain policy governing Controlled Pilot Pre-Flight (REL-002, final.pdf pp. 15 & 143)
 * and Phased Cohort Expansion Gates (REL-003, final.pdf pp. 15-16).
 *
 * <p>Canonical thresholds from {@code final.pdf} §2.4 (pp. 15-16):
 * <ul>
 *   <li>Pilot Cohort 0: strictly {@code 50..300} students from a single class; strictly forbidden
 *       immediately before or during official exam weeks.</li>
 *   <li>Cohort Expansion Gate (72h sustained window):
 *       <ul>
 *         <li>{@code observationWindowHours >= 72}</li>
 *         <li>{@code server5xxRatePercent < 0.5}</li>
 *         <li>{@code apiP95LatencyMs < 500}</li>
 *         <li>{@code openSev1Count == 0}</li>
 *         <li>{@code unresolvedTopComplaintsCount == 0} (resolved or documented active workaround)</li>
 *         <li>{@code !examWeekOrPreExamFreeze}</li>
 *       </ul>
 *   </li>
 * </ul></p>
 */
public final class CohortExpansionGateEvaluator {

    public static final int PILOT_MIN_STUDENTS = 50;
    public static final int PILOT_MAX_STUDENTS = 300;
    public static final int REQUIRED_OBSERVATION_HOURS = 72;
    public static final double MAX_5XX_RATE_PERCENT = 0.5d;
    public static final long MAX_API_P95_LATENCY_MS = 500L;

    public static final int COHORT_1_MAX_STUDENTS = 1_000;
    public static final int COHORT_2_MAX_STUDENTS = 3_000;
    public static final int COHORT_3_MAX_STUDENTS = 10_000;
    public static final int COHORT_4_MAX_STUDENTS = 30_000;

    /**
     * Pre-flight snapshot before opening Cohort 0 (Limited Pilot — REL-002).
     */
    public record PilotPreFlightInput(
            int plannedStudentCount,
            boolean singleClassCohort,
            boolean examWeekOrPreExamFreeze,
            int openSev1Count,
            boolean goLiveChecklistSigned
    ) {
    }

    /**
     * 72-hour production telemetry & operational triage snapshot for Cohort Expansion (REL-003).
     */
    public record CohortTelemetrySnapshot(
            int currentCohortStudents,
            int observationWindowHours,
            double server5xxRatePercent,
            long apiP95LatencyMs,
            int openSev1Count,
            int unresolvedTopComplaintsCount,
            boolean examWeekOrPreExamFreeze
    ) {
    }

    /**
     * Deterministic gate evaluation result with machine-readable blocking reasons and recommended next ceiling.
     */
    public record GateDecision(
            boolean approved,
            String targetStage,
            int recommendedMaxStudents,
            List<String> blockingReasons
    ) {
        public GateDecision {
            blockingReasons = List.copyOf(Objects.requireNonNull(blockingReasons, "blockingReasons"));
        }
    }

    /**
     * Evaluates whether Cohort 0 (Limited Pilot — 50..300 students) is safe to launch (REL-002).
     */
    public GateDecision evaluatePilotLaunch(PilotPreFlightInput input) {
        Objects.requireNonNull(input, "input must not be null");
        List<String> reasons = new ArrayList<>();

        if (!input.goLiveChecklistSigned()) {
            reasons.add("REL-001_UNSIGNED: Go-Live readiness checklist (Appendix B) is not formally signed off.");
        }
        if (input.openSev1Count() > 0) {
            reasons.add("OPEN_SEV1_BLOCKER: Cannot launch Pilot with open Sev-1 defects (count=" + input.openSev1Count() + ").");
        }
        if (input.examWeekOrPreExamFreeze()) {
            reasons.add("EXAM_WEEK_BAN: Launching Pilot immediately before or during exam week is strictly forbidden (final.pdf p. 15).");
        }
        if (!input.singleClassCohort()) {
            reasons.add("MULTI_CLASS_PILOT_FORBIDDEN: Pilot Cohort 0 must target a single class/grade cohort first.");
        }
        if (input.plannedStudentCount() < PILOT_MIN_STUDENTS || input.plannedStudentCount() > PILOT_MAX_STUDENTS) {
            reasons.add("PILOT_SIZE_OUT_OF_RANGE: Pilot cohort size must be between "
                    + PILOT_MIN_STUDENTS + " and " + PILOT_MAX_STUDENTS + " students (actual=" + input.plannedStudentCount() + ").");
        }

        boolean approved = reasons.isEmpty();
        return new GateDecision(
                approved,
                "COHORT_0_PILOT",
                approved ? PILOT_MAX_STUDENTS : 0,
                reasons);
    }

    /**
     * Evaluates the 72-hour production gate before expanding to the next student cohort wave (REL-003).
     */
    public GateDecision evaluateExpansionGate(CohortTelemetrySnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot must not be null");
        List<String> reasons = new ArrayList<>();

        if (snapshot.currentCohortStudents() < PILOT_MIN_STUDENTS) {
            reasons.add("PILOT_NOT_COMPLETED: Current active cohort (" + snapshot.currentCohortStudents()
                    + ") is below minimum Pilot baseline (" + PILOT_MIN_STUDENTS + ").");
        }
        if (snapshot.observationWindowHours() < REQUIRED_OBSERVATION_HOURS) {
            reasons.add("INSUFFICIENT_OBSERVATION_WINDOW: Requires >= " + REQUIRED_OBSERVATION_HOURS
                    + " continuous hours of stability (actual=" + snapshot.observationWindowHours() + "h).");
        }
        if (Double.isNaN(snapshot.server5xxRatePercent())
                || snapshot.server5xxRatePercent() < 0.0d
                || snapshot.server5xxRatePercent() >= MAX_5XX_RATE_PERCENT) {
            reasons.add("HIGH_5XX_ERROR_RATE: Server 5xx rate must be strictly < "
                    + MAX_5XX_RATE_PERCENT + "% over 72h (actual=" + snapshot.server5xxRatePercent() + "%).");
        }
        if (snapshot.apiP95LatencyMs() < 0L || snapshot.apiP95LatencyMs() >= MAX_API_P95_LATENCY_MS) {
            reasons.add("HIGH_API_P95_LATENCY: API p95 latency must be strictly < "
                    + MAX_API_P95_LATENCY_MS + "ms (actual=" + snapshot.apiP95LatencyMs() + "ms).");
        }
        if (snapshot.openSev1Count() != 0) {
            reasons.add("OPEN_SEV1_DEFECTS: Open Sev-1 critical bug count must be 0 (actual=" + snapshot.openSev1Count() + ").");
        }
        if (snapshot.unresolvedTopComplaintsCount() != 0) {
            reasons.add("UNRESOLVED_RECURRING_COMPLAINTS: Top recurring student complaints must be resolved or mitigated (open="
                    + snapshot.unresolvedTopComplaintsCount() + ").");
        }
        if (snapshot.examWeekOrPreExamFreeze()) {
            reasons.add("EXAM_CODE_FREEZE_ACTIVE: Cohort expansion is blocked during active exam freeze window.");
        }

        NextCohortStage nextStage = resolveNextStage(snapshot.currentCohortStudents());
        boolean approved = reasons.isEmpty();
        return new GateDecision(
                approved,
                nextStage.stageCode(),
                approved ? nextStage.maxStudents() : snapshot.currentCohortStudents(),
                reasons);
    }

    private NextCohortStage resolveNextStage(int currentStudents) {
        if (currentStudents <= PILOT_MAX_STUDENTS) {
            return new NextCohortStage("COHORT_1_1000", COHORT_1_MAX_STUDENTS);
        }
        if (currentStudents <= COHORT_1_MAX_STUDENTS) {
            return new NextCohortStage("COHORT_2_3000", COHORT_2_MAX_STUDENTS);
        }
        if (currentStudents <= COHORT_2_MAX_STUDENTS) {
            return new NextCohortStage("COHORT_3_10000", COHORT_3_MAX_STUDENTS);
        }
        return new NextCohortStage("COHORT_4_MULTI_TEACHER_30000", COHORT_4_MAX_STUDENTS);
    }

    private record NextCohortStage(String stageCode, int maxStudents) {
    }
}
