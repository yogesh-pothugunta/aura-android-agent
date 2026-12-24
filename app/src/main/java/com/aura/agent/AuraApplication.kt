package com.aura.agent

import android.app.Application
import com.aura.agent.agent.AuraAgentEngine
import com.aura.agent.agent.VoiceController
import com.aura.agent.data.AuraStore

class AuraApplication : Application() {

    lateinit var store: AuraStore
        private set

    lateinit var voiceController: VoiceController
        private set

    lateinit var agentEngine: AuraAgentEngine
        private set

    override fun onCreate() {
        super.onCreate()
        store = AuraStore(this)
        voiceController = VoiceController(this)
        agentEngine = AuraAgentEngine(store, voiceController)
    }

    override fun onTerminate() {
        voiceController.release()
        super.onTerminate()
    }
}
