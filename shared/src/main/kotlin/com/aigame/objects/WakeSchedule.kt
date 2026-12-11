package com.aigame.objects

// הטווח שממנו מוגרל הזמן עד ההתעוררות הבאה, במילישניות.
// ברירת המחדל מההגדרות (ServiceWiring.wakeSchedule); טווח שנשמר בפאנל — ב-PartyClock.
data class WakeSchedule(val minMs: Long, val maxMs: Long)
