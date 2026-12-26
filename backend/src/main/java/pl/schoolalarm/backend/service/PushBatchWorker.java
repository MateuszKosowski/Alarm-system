package pl.schoolalarm.backend.service;

/** Processes one bounded batch and reports progress to the dispatcher watchdog. */
interface PushBatchWorker {
    int processBatch(Runnable progress);
}
