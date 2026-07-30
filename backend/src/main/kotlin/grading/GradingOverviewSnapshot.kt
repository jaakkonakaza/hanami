package fi.aalto.cs.hanami.grading

internal fun buildGradingOverviewSnapshot(rows: List<EffectiveAssignmentRow>): GradingOverviewSnapshot {
    fun notStarted(group: List<EffectiveAssignmentRow>) = group.count { it.assessmentStatus == null }

    fun draft(group: List<EffectiveAssignmentRow>) = group.count { it.assessmentStatus == AssessmentStatus.DRAFT }

    fun ready(group: List<EffectiveAssignmentRow>) = group.count { it.assessmentStatus == AssessmentStatus.READY }

    fun sent(group: List<EffectiveAssignmentRow>) = group.count { it.assessmentStatus == AssessmentStatus.SENT }

    val exercises =
        rows
            .groupBy(EffectiveAssignmentRow::exerciseId)
            .map { (exerciseId, group) ->
                GradingExerciseSummary(
                    exerciseId = exerciseId,
                    assigned = group.size,
                    notStarted = notStarted(group),
                    draft = draft(group),
                    ready = ready(group),
                    sent = sent(group),
                    graders = group.mapTo(mutableSetOf(), EffectiveAssignmentRow::assigneeUserId).size,
                )
            }.sortedBy(GradingExerciseSummary::exerciseId)
    val workloads =
        rows
            .groupBy { it.assigneeUserId to it.exerciseId }
            .map { (key, group) ->
                GraderExerciseWorkload(
                    userId = key.first,
                    exerciseId = key.second,
                    count = group.size,
                    notStarted = notStarted(group),
                    draft = draft(group),
                    ready = ready(group),
                    sent = sent(group),
                )
            }.sortedWith(compareBy(GraderExerciseWorkload::userId, GraderExerciseWorkload::exerciseId))
    return GradingOverviewSnapshot(
        summary =
            GradingOverviewSummary(
                assigned = rows.size,
                notStarted = notStarted(rows),
                draft = draft(rows),
                ready = ready(rows),
                sent = sent(rows),
            ),
        exercises = exercises,
        workloads = workloads,
    )
}
