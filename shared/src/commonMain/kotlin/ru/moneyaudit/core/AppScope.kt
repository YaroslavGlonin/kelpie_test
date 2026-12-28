package ru.moneyaudit.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** Один scope на приложение: coordinator и отложенные задачи живут здесь. */
class AppScope(
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    fun cancel() {
        scope.cancel()
    }
}
