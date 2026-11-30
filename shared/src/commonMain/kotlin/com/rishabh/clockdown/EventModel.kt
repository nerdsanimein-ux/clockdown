package com.rishabh.clockdown

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

// One timer or class. Shared by both apps; the Android database around it (DAO, migrations) stays in the app.

const val MANUAL = "manual"
const val AMIZONE = "amizone"

@Entity(tableName = "events", indices = [Index(value = ["amizoneId"], unique = true)])
data class Event(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val startMillis: Long,
    /** 0 = no alarm, only the notification at start. Ignored for amizone events (see class alarm settings). */
    val alarmMinutes: Int = 15,
    val source: String = MANUAL,
    val amizoneId: Long? = null,
    val courseCode: String? = null,
    val faculty: String? = null,
    val room: String? = null,
    val endMillis: Long? = null,
    /** Look chosen in the editor; null means derive a stable default (see Style.kt). */
    val emoji: String? = null,
    val colorIdx: Int? = null,
    val progressStyle: Int? = null,
    /** A [WidgetStyle] id, or null to follow the default (see resolveStyle). */
    val widgetStyle: String? = null,
    /** Amizone's own mark for THIS class from its timetable (AttndColor): "P" present, "A" absent, null not marked / unknown. */
    val amizoneMark: String? = null,
)
