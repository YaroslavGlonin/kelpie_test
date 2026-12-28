package ru.moneyaudit.core

import kotlin.time.Clock as KotlinxClock

/** Время инжектится, а не вызывается напрямую: TTV измеряется детерминированными тестами. */
fun interface AppClock {
    fun nowMillis(): Long
}

object SystemClock : AppClock {
    override fun nowMillis(): Long = KotlinxClock.System.now().toEpochMilliseconds()
}

/** Детерминированный генератор id: идемпотентные ключи и id попыток аудита. */
interface IdGenerator {
    fun next(prefix: String): String
}

class HashingIdGenerator(
    private val clock: AppClock,
    private var salt: Long = 0L,
) : IdGenerator {
    override fun next(prefix: String): String {
        salt += 1
        val hash = Hash.fnv1a32("${clock.nowMillis()}|$salt")
        return "$prefix-$hash"
    }
}

/** FNV-1a 32-bit. Один хеш-примитив используется и для бакетинга A/B, и для id. */
object Hash {
    fun fnv1a32(input: String): Int {
        // 0x811C9DC5 больше Int.MAX_VALUE — берём ровно его 32 бита.
        var hash = 0x811C9DC5.toInt()
        for (byte in input.encodeToByteArray()) {
            hash = hash xor byte.toInt()
            hash *= 0x01000193
        }
        return hash
    }

    /** Беззнаковое значение хеша: бакеты не зависят от знака Int. */
    fun unsigned(input: String): Long = fnv1a32(input).toLong() and 0xFFFFFFFFL
}
