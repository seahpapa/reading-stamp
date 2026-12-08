package com.syntaxerror.readingstamp.media.recording

/**
 * ADTS 시험 도우미.
 *
 * 프레임 하나는 7바이트 머리와 [payload]바이트 몸통이다(길이 = payload + 7). 머리는 AAC-LC·모노이고 프레임마다
 * 원시 블록이 1개(1024표본)다. [sfIndex]는 표본율 번호이며 기본 4는 44.1kHz다. 몸통은 0으로 채운다. 읽는 쪽이 보는 것은
 * 머리뿐이다.
 */
fun adtsFrame(payload: Int, sfIndex: Int = 4): ByteArray {
    val len = payload + 7
    val header = intArrayOf(
        0xFF,
        0xF1,
        (1 shl 6) or (sfIndex shl 2),
        (1 shl 6) or ((len shr 11) and 3),
        (len shr 3) and 0xFF,
        ((len and 7) shl 5) or 0x1F,
        0xFC
    ).map { it.toByte() }.toByteArray()
    return header + ByteArray(payload)
}

/** 같은 프레임 [count]개를 이어 붙인 바이트. 한 프레임은 `payload + 7`바이트다. */
fun adtsFrames(count: Int, payload: Int = 100, sfIndex: Int = 4): ByteArray {
    val frame = adtsFrame(payload, sfIndex)
    val bytes = ByteArray(frame.size * count)
    repeat(count) { frame.copyInto(bytes, destinationOffset = it * frame.size) }
    return bytes
}
