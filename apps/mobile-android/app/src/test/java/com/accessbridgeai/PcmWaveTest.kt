package com.accessbridgeai
import org.junit.Test
import org.junit.Assert.*
import java.nio.ByteBuffer
import java.nio.ByteOrder
class PcmWaveTest {
    @Test fun waveHeaderMatchesActualAudio() {
        val pcm = byteArrayOf(1,2,3,4)
        val wav = PcmWave.encode(pcm)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF",String(wav.copyOfRange(0,4)))
        assertEquals(16000,b.getInt(24)); assertEquals(pcm.size,b.getInt(40))
        assertEquals(wav.size-8,b.getInt(4)); assertArrayEquals(pcm,wav.copyOfRange(44,wav.size))
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsUnalignedSamples() { PcmWave.encode(byteArrayOf(1)) }
    @Test(expected=IllegalArgumentException::class) fun rejectsOversizedRecording() { PcmWave.encode(ByteArray(640002)) }
}
