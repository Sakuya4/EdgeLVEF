package com.example.test2.domain

class Guidance {
    private val reverse = mapOf("LEFT" to "RIGHT", "HEADWARD" to "FOOTWARD",
        "TILT_FORWARD" to "TILT_BACKWARD", "ROCK_LEFT" to "ROCK_RIGHT",
        "ROTATE_CW" to "ROTATE_CCW")
    private var lastDirection = ""
    private var candidate = ""
    private var votes = 0
    var ready = false
        private set

    fun accept(label: String, confidence: Double, margin: Double): String {
        ready = false
        if (!(confidence >= .50 && margin >= .15)) {
            pause()
            return "UNCERTAIN"
        }
        votes = if (label == candidate) votes + 1 else 1
        candidate = label
        if (label == "HOLD") {
            ready = votes >= 2
            return label
        }
        val reversing = reverse[lastDirection] == label || reverse[label] == lastDirection
        if (votes < (if (reversing) 3 else 2)) return if (reversing) "REVERSAL" else "CHECKING"
        lastDirection = label
        return label
    }

    fun pause() {
        candidate = ""
        votes = 0
        ready = false
    }

    fun reset() {
        pause()
        lastDirection = ""
    }
}
