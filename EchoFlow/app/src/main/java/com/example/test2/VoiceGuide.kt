package com.example.test2

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

class VoiceGuide(private val context:Context, private val unavailable:()->Unit) {
    private var tts:TextToSpeech? = null
    private var ready=false
    private var pending=""
    fun say(text:String) {
        pending=text.take(80)
        tts?.stop()
        if (pending.isEmpty()) return
        if (tts==null) {
            tts=TextToSpeech(context.applicationContext) { status ->
                val engine=tts ?: return@TextToSpeech
                val voice=if(status==TextToSpeech.SUCCESS)
                    engine.voices?.filter { !it.isNetworkConnectionRequired && it.locale.language=="zh" }
                        ?.maxByOrNull { if(it.locale==Locale.TAIWAN) 2 else if(it.locale.country=="CN") 1 else 0 }
                    else null
                if (voice==null || engine.setVoice(voice)!=TextToSpeech.SUCCESS) {
                    close()
                    unavailable()
                } else {
                    ready=true
                    say(pending)
                }
            }
        } else if (ready) tts?.speak(pending,TextToSpeech.QUEUE_FLUSH,null,"guidance")
    }
    fun close() {
        pending=""
        ready=false
        tts?.stop()
        tts?.shutdown()
        tts=null
    }
}
