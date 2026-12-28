package ru.moneyaudit.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

/**
 * Результат одного шага UDF: новый state +.effects, которые должен выполнить внешний мир.
 * Reducer обязан быть чистым: он не вызывает сеть, аналитику и навигацию.
 */
data class Reduction<S, E>(
    val state: S,
    val effects: List<E> = emptyList(),
)

/**
 * Единственная UDF-граница всего проекта.
 * Вход один — dispatch(action). Выход один — state (StateFlow) и effects (Flow для одного потребителя).
 */
interface Store<S, A, E> {
    val state: StateFlow<S>

    /** Только один подписчик (Coordinator). Гарантирует, что эффект не выполнится дважды. */
    val effects: Flow<E>

    fun dispatch(action: A)
}

class DefaultStore<S, A, E>(
    initial: S,
    private val reducer: (S, A) -> Reduction<S, E>,
) : Store<S, A, E> {

    private val mutableState = MutableStateFlow(initial)
    private val effectChannel = Channel<E>(Channel.UNLIMITED)

    override val state: StateFlow<S> = mutableState.asStateFlow()
    override val effects: Flow<E> = effectChannel.receiveAsFlow()

    override fun dispatch(action: A) {
        val reduction = reducer(mutableState.value, action)
        mutableState.value = reduction.state
        reduction.effects.forEach { effect -> effectChannel.trySend(effect) }
    }
}
