package com.accessbridgeai

import java.nio.ByteBuffer
import java.nio.ByteOrder

object PcmWave {
    fun encode(pcm: ByteArray): ByteArray {
        require(pcm.size % 2 == 0 && pcm.size <= 640000)
        return ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray())
            putInt(16); putShort(1); putShort(1); putInt(16000); putInt(32000)
            putShort(2); putShort(16); put("data".toByteArray()); putInt(pcm.size); put(pcm)
        }.array()
    }
}
