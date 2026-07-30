package fi.aalto.cs.hanami.concurrency

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking

fun CoroutineScope.cancelAndJoinScope() {
    val scopeJob = this.coroutineContext.job
    runBlocking { scopeJob.cancelAndJoin() }
}
