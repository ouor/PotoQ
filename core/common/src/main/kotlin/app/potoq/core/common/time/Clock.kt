package app.potoq.core.common.time

/** 시각 주입점(테스트에서 고정). epoch ms UTC. */
fun interface Clock {
    fun nowMs(): Long

    companion object {
        val SYSTEM = Clock { System.currentTimeMillis() }
    }
}
