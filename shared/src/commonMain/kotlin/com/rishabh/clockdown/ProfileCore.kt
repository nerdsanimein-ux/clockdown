@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package com.rishabh.clockdown

import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.io.encoding.Base64

/** What the fee card on Amizone's Home says: the amount ("123000.00") and its lines ("Due date : 20/12/2026", late fees). */
data class FeeDue(val amount: String, val lines: List<String>) {
    val dueDate: LocalDate? get() = lines.firstNotNullOfOrNull { l -> if ("due date" in l.lowercase()) Profile.date(l) else null }
    val amountValue: Double get() = amount.replace(",", "").toDoubleOrNull() ?: 0.0
}

/** The student's own details, read from Amizone during sync. Kept on the phone only. [photo]: the small Amizone photo (JPEG bytes). */
data class StudentProfile(
    val name: String,
    val enrolment: String,
    val campus: String,
    val photoUrl: String? = null,
    val photo: ByteArray? = null,
    val email: String? = null,
    val libraryId: String? = null,
    val dob: LocalDate? = null,
    val fee: FeeDue? = null,
    val updatedAt: Long = 0,
) {
    /** For Community: "gurugram" when Amizone says Gurugram (or Gurgaon), else "other". */
    val campusId get() = if (Regex("gurugram|gurgaon", RegexOption.IGNORE_CASE).containsMatchIn(campus)) "gurugram" else "other"
    fun adult(today: LocalDate) = dob?.let { d -> today.year - d.year - (if (today.month.ordinal < d.month.ordinal || (today.month == d.month && today.day < d.day)) 1 else 0) >= 18 }
}

object Profile {
    private val dateRx = Regex("(\\d{1,2})/(\\d{1,2})/(\\d{4})")

    /** The first dd/mm/yyyy in [s]. */
    fun date(s: String): LocalDate? = dateRx.find(s)?.destructured?.let { (d, m, y) -> runCatching { LocalDate(y.toInt(), m.toInt(), d.toInt()) }.getOrNull() }

    private fun text(html: String) = LmsParse.text(html).replace(Regex("\\s+"), " ").trim()

    /** From the full /Home page's header: (name, enrolment number, campus, photo address). Null if the header isn't there. */
    fun header(html: String): StudentProfile? {
        val userInfo = Regex("(?s)<span[^>]*class=\"[^\"]*user-info[^\"]*\"[^>]*>(.*?)</span>").find(html)?.groupValues?.get(1) ?: return null
        val info = text(userInfo)
        val enrolment = Regex("\\b[A-Z]\\d{9,14}\\b").find(info)?.value ?: return null
        val name = titleCase(info.substringBefore(enrolment).trim().replace(Regex("^(Mr|Ms|Mrs|Miss|Dr)\\.?\\s+", RegexOption.IGNORE_CASE), ""))
        val campus = Regex("(?s)<h4[^>]*class=\"[^\"]*align-middle[^\"]*\"[^>]*>(.*?)</h4>").find(html)?.groupValues?.get(1)?.let(::text).orEmpty()
        val photoTag = Regex("<img[^>]*nav-user-photo[^>]*>").find(html)?.value
        val photo = photoTag?.let { Regex("src=\"([^\"]+)\"").find(it)?.groupValues?.get(1)?.replace("&amp;", "&") }
        return StudentProfile(name.ifBlank { "Student" }, enrolment, campus, photoUrl = photo)
    }

    /** From the /Home/_Home dashboard: the fee card, the library user id and the Amity email. Missing parts stay null. */
    fun dashboard(html: String, into: StudentProfile): StudentProfile {
        val feeBox = Regex("(?s)Fee Due.*?</ul>").find(html)?.value
        val fee = feeBox?.let { box ->
            val amount = Regex("info-box-number[^>]*>\\s*([0-9.,]+)").find(box)?.groupValues?.get(1)
            val lines = Regex("(?s)<li[^>]*>(.*?)</li>").findAll(box).map { text(it.groupValues[1]).trimEnd('.') }.filter { it.isNotBlank() }.toList()
            amount?.let { FeeDue(it, lines) }
        }
        val library = Regex("(?s)OPAC.*?User-id\\s*:\\s*</b>\\s*([^<\\s]+)", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        val email = Regex("(?s)Email-id\\s*:\\s*</b>.*?([A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        return into.copy(fee = fee ?: into.fee, libraryId = library ?: into.libraryId, email = email ?: into.email)
    }

    /** From /MyProfile/Home: the date of birth (the first dd/mm/yyyy after its label). Nothing else on that page is read. */
    fun dob(html: String): LocalDate? = Regex("(?s)Date\\s*Of\\s*Birth(.{0,400})", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.let(::date)

    /** "123000.00" -> "₹1,23,000" (Indian grouping, no paise when they're zero). */
    fun rupees(amount: String): String {
        val v = amount.replace(",", "").toDoubleOrNull() ?: return amount
        val whole = v.toLong()
        val paise = ((v - whole) * 100 + 0.5).toInt()
        val s = whole.toString()
        val grouped = if (s.length <= 3) s else s.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + s.takeLast(3)
        return "₹" + grouped + if (paise > 0) "." + paise.toString().padStart(2, '0') else ""
    }

    fun toJson(p: StudentProfile): String = JsonObject(buildMap {
        put("name", JsonPrimitive(p.name)); put("enrolment", JsonPrimitive(p.enrolment)); put("campus", JsonPrimitive(p.campus))
        p.photoUrl?.let { put("photoUrl", JsonPrimitive(it)) }
        p.photo?.let { put("photo", JsonPrimitive(Base64.encode(it))) }
        p.email?.let { put("email", JsonPrimitive(it)) }
        p.libraryId?.let { put("library", JsonPrimitive(it)) }
        p.dob?.let { put("dob", JsonPrimitive(it.toString())) }
        p.fee?.let { put("feeAmount", JsonPrimitive(it.amount)); put("feeLines", JsonArray(it.lines.map(::JsonPrimitive))) }
        put("at", JsonPrimitive(p.updatedAt))
    }).toString()

    fun fromJson(json: String): StudentProfile? = runCatching {
        val o = Json.parseToJsonElement(json).jsonObject
        fun s(k: String) = o[k]?.jsonPrimitive?.content
        StudentProfile(
            name = s("name")!!, enrolment = s("enrolment")!!, campus = s("campus").orEmpty(), photoUrl = s("photoUrl"),
            photo = s("photo")?.let { Base64.decode(it) }, email = s("email"), libraryId = s("library"),
            dob = s("dob")?.let { LocalDate.parse(it) },
            fee = s("feeAmount")?.let { FeeDue(it, o["feeLines"]?.jsonArray?.map { l -> l.jsonPrimitive.content }.orEmpty()) },
            updatedAt = o["at"]?.jsonPrimitive?.longOrNull ?: 0,
        )
    }.getOrNull()
}
