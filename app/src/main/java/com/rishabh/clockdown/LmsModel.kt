package com.rishabh.clockdown

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

// The LMS types and the Due soon logic are in the shared module (LmsCore.kt); saving them stays here.

/** One accent colour per course, the same on every screen and the widget. */
fun lmsColor(courseId: Int) = Math.floorMod(courseId, PALETTE_SIZE)

/** Saving and loading the snapshot. One JSON string; any problem reading it just means "nothing saved". */
object LmsStore {
    private fun p(ctx: Context) = ctx.getSharedPreferences("lms_data", Context.MODE_PRIVATE)

    fun load(ctx: Context): LmsSnapshot? = try { p(ctx).getString("snapshot", null)?.let { fromJson(JSONObject(it)) } } catch (e: Exception) { null }

    fun save(ctx: Context, s: LmsSnapshot) { p(ctx).edit().putString("snapshot", toJson(s).toString()).apply() }

    /** Sign-out: forget everything LMS, including the downloaded files and scans. */
    fun clear(ctx: Context) {
        p(ctx).edit().clear().apply()
        java.io.File(ctx.filesDir, LMS_FILES).deleteRecursively()
        java.io.File(ctx.filesDir, SCANS).deleteRecursively()
        java.io.File(ctx.cacheDir, "scan-pages").deleteRecursively()
    }

    const val LMS_FILES = "lms_files"
    const val SCANS = "scans"

    // ---- little things that live next to the snapshot
    fun failure(ctx: Context): String? = p(ctx).getString("failure", null)
    fun setFailure(ctx: Context, why: String?) { p(ctx).edit().apply { if (why == null) remove("failure") else putString("failure", why) }.apply() }
    fun triedAt(ctx: Context) = p(ctx).getLong("triedAt", 0)
    fun setTriedAt(ctx: Context, at: Long) { p(ctx).edit().putLong("triedAt", at).apply() }
    fun reminderKeys(ctx: Context): Set<String> = p(ctx).getStringSet("reminderKeys", emptySet()).orEmpty()
    fun setReminderKeys(ctx: Context, keys: Set<String>) { p(ctx).edit().putStringSet("reminderKeys", keys).apply() }
    fun reportedAt(ctx: Context, kind: String) = p(ctx).getLong("reported:$kind", 0)
    fun setReportedAt(ctx: Context, kind: String, at: Long) { p(ctx).edit().putLong("reported:$kind", at).apply() }

    fun toJson(s: LmsSnapshot) = JSONObject().put("base", s.base).put("sem", s.semester).put("at", s.updatedAt).put("partial", s.partial)
        .put("courses", JSONArray(s.courses.map { c ->
            JSONObject().put("id", c.id).put("name", c.name).put("short", c.shortName).put("read", c.readAt).put("sections", JSONArray(c.sections.map { sec ->
                JSONObject().put("n", sec.number).put("t", sec.title).put("items", JSONArray(sec.items.map { i ->
                    JSONObject().put("id", i.cmid).put("type", i.type).put("name", i.name).put("badge", i.badge ?: JSONObject.NULL)
                        .put("note", i.note ?: JSONObject.NULL).put("dates", i.dates ?: JSONObject.NULL).put("url", i.url ?: JSONObject.NULL)
                }))
            }))
        }))
        .put("assigns", JSONArray(s.assigns.map { a ->
            JSONObject().put("id", a.cmid).put("course", a.courseId).put("name", a.name)
                .put("openT", a.openText ?: JSONObject.NULL).put("dueT", a.dueText ?: JSONObject.NULL)
                .put("open", a.openMs ?: JSONObject.NULL).put("due", a.dueMs ?: JSONObject.NULL)
                .put("stT", a.statusText ?: JSONObject.NULL).put("st", a.status?.name ?: JSONObject.NULL)
                .put("grT", a.gradingText ?: JSONObject.NULL).put("remT", a.remainingText ?: JSONObject.NULL).put("modT", a.modifiedText ?: JSONObject.NULL)
                .put("cm", a.comments ?: JSONObject.NULL).put("intro", a.intro)
                .put("fb", JSONArray(a.feedback.map { JSONArray().put(it.first).put(it.second) })).put("at", a.fetchedAt).put("type", a.type)
        }))
        .put("updates", JSONArray(s.updates.map { u ->
            JSONObject().put("id", u.id).put("at", u.at).put("kind", u.kind).put("title", u.title).put("text", u.text).put("url", u.url ?: JSONObject.NULL).put("read", u.read)
        }))

    private fun JSONObject.s(k: String) = if (isNull(k)) null else getString(k)
    /** Like [s], for fields that data saved by older versions doesn't have. */
    private fun JSONObject.optS(k: String) = if (!has(k) || isNull(k)) null else getString(k)
    private fun JSONObject.l(k: String) = if (isNull(k)) null else getLong(k)

    fun fromJson(o: JSONObject): LmsSnapshot {
        fun <T> JSONArray.map2(f: (JSONObject) -> T) = (0 until length()).map { f(getJSONObject(it)) }
        return LmsSnapshot(
            o.getString("base"), o.getString("sem"), o.getLong("at"), o.getBoolean("partial"),
            o.getJSONArray("courses").map2 { c ->
                LmsCourse(c.getInt("id"), c.getString("name"), c.getString("short"), c.getJSONArray("sections").map2 { sec ->
                    LmsSection(sec.getInt("n"), sec.getString("t"), sec.getJSONArray("items").map2 { i ->
                        LmsItem(i.getInt("id"), i.getString("type"), i.getString("name"), i.s("badge"), i.optS("note"), i.optS("dates"), i.optS("url"))
                    })
                }, c.getLong("read"))
            },
            o.getJSONArray("assigns").map2 { a ->
                LmsAssign(
                    a.getInt("id"), a.getInt("course"), a.getString("name"), a.s("openT"), a.s("dueT"), a.l("open"), a.l("due"),
                    a.s("stT"), a.s("st")?.let { runCatching { SubStatus.valueOf(it) }.getOrNull() }, a.s("grT"), a.s("remT"), a.s("modT"),
                    if (a.isNull("cm")) null else a.getInt("cm"), a.getString("intro"),
                    a.getJSONArray("fb").let { f -> (0 until f.length()).map { f.getJSONArray(it).let { r -> r.getString(0) to r.getString(1) } } },
                    a.getLong("at"), a.optString("type", "assign").ifBlank { "assign" },
                )
            },
            o.optJSONArray("updates")?.map2 { u ->
                LmsUpdate(u.getLong("id"), u.getLong("at"), u.getString("kind"), u.getString("title"), u.getString("text"), u.s("url"), u.getBoolean("read"))
            }.orEmpty(),
        )
    }
}
