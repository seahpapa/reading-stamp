package com.syntaxerror.readingstamp.media.recording

import android.app.Application

/**
 * 녹음 허브·서비스 시험용 Application. 녹음 서비스는 Application에서 허브를 찾으므로 시험이 만든 허브를 여기에 넣는다.
 * 앱의 ReadingStampApp은 DB·WorkManager까지 띄워 시험에서 쓰지 않는다.
 */
class RecorderTestApp : Application(), RecorderHubOwner {
    override lateinit var recorder: RecorderHub
}
