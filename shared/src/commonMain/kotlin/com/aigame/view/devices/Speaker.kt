package com.aigame.view.devices

// הרמקול: מנגן WAV ומדווח עוצמה תוך כדי — זה מה שמזיז את הפה.
interface Speaker {
    /** חוזר כשהצליל נגמר. ביטול עוצר את הצליל מיד. */
    suspend fun play(wav: ByteArray, onLevel: (Float) -> Unit)
}
