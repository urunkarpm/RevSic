package com.revsic.app.data

/** Selects the in-flight local job to reattach to after process/activity recreation. */
internal object AnalysisRecovery {
    fun findResumable(history: List<AnalysisJob>, preferredJobId: String?): AnalysisJob? {
        val activeJobs = history.filter {
            it.status == AnalysisJobStatus.QUEUED || it.status == AnalysisJobStatus.RUNNING
        }
        return activeJobs.firstOrNull { it.id == preferredJobId } ?: activeJobs.firstOrNull()
    }
}
