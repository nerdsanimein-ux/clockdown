package com.rishabh.clockdown

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

// Shaped like Amizone's real pages (Dec 2026), with made-up details.
class ProfileTest {
    private val home = """
        <div class="navbar-header pull-left"><h4 class="align-middle white margin-left-20">Amity University Gurugram</h4></div>
        <li class="light-blue"><a data-toggle="dropdown" href="#">
          <img class="nav-user-photo" src="https://img.amizone.net/AzureImageNew.ashx?Type=1&amp;ID=abc-123" alt="" />
          <span class="user-info"> Mr AARAV SHARMA <small>A50105224123</small></span></a></li>
    """
    private val dashboard = """
        <div class="info-box bg-b-pink"><span class="info-box-text">Fee Due <span class="info-box-number">123000.00</span></span>
        <ul class="small clearfix clear-fix"><li>Due date : 20/12/2026</li><li>Late Fee Rs.100/- per day upto 30/12/2026</li>
        <li>Late Fee Rs.5000/- upto 14/01/2027</li><li>Late Fee Rs.10000/- from 15/01/2027.</li></ul>
        <a class="btn btn-minier btn-yellow">Pay Now</a></div>
        <div class="widget-box"><div class="widget-body"><h4 class="widget-header">Amity Central Library(OPAC)</h4>
        <div class="widget-main pos-rel"><p><b><i class="fa fa-user red"></i> User-id :</b> 1234567 <b class="margin-left-20"><i class="fa fa-key green"></i> Password :</b> <a id="dlPass">Show</a></p></div></div></div>
        <div class="widget-box"><h4 class="widget-header">Email</h4><div class="widget-body"><div class="widget-main pos-rel"><form><p>
        <b>Email-id :</b> <a href="#">aarav.sharma@amitygurugram.edu.in</a></p></form></div></div></div>
    """
    private val myProfile = """
        <label class="control-label">Full Name of the Student</label><label>AARAV SHARMA</label>
        <label class="control-label">Date Of Birth</label><label>12/03/2006</label><label class="control-label">Sex</label><label>M</label>
    """

    @Test fun readsTheWholeProfile() {
        val head = Profile.header(home)!!
        assertEquals("Aarav Sharma", head.name)
        assertEquals("A50105224123", head.enrolment)
        assertEquals("Amity University Gurugram", head.campus)
        assertEquals("gurugram", head.campusId)
        assertEquals("https://img.amizone.net/AzureImageNew.ashx?Type=1&ID=abc-123", head.photoUrl)
        val p = Profile.dashboard(dashboard, head).copy(dob = Profile.dob(myProfile))
        assertEquals("123000.00", p.fee!!.amount)
        assertEquals(LocalDate(2026, 12, 20), p.fee!!.dueDate)
        assertEquals("Late Fee Rs.10000/- from 15/01/2027", p.fee!!.lines.last())
        assertEquals("1234567", p.libraryId)
        assertEquals("aarav.sharma@amitygurugram.edu.in", p.email)
        assertEquals(LocalDate(2006, 3, 12), p.dob)
        assertEquals(true, p.adult(LocalDate(2026, 12, 15)))
        assertEquals(false, p.copy(dob = LocalDate(2009, 1, 1)).adult(LocalDate(2026, 12, 15)))
    }

    @Test fun otherCampusAndMissingHeader() {
        assertEquals("other", Profile.header(home.replace("Gurugram", "Gwalior"))!!.campusId)
        assertNull(Profile.header("<html>login page</html>"))
    }

    @Test fun rupees() {
        assertEquals("₹1,23,000", Profile.rupees("123000.00"))
        assertEquals("₹950", Profile.rupees("950"))
        assertEquals("₹12,34,567.50", Profile.rupees("1234567.5"))
    }

    @Test fun jsonRoundTrip() {
        val p = Profile.dashboard(dashboard, Profile.header(home)!!).copy(dob = LocalDate(2006, 3, 12), photo = byteArrayOf(1, 2, 3), updatedAt = 42)
        val back = Profile.fromJson(Profile.toJson(p))!!
        assertEquals(p.copy(photo = null), back.copy(photo = null))
        assertContentEquals(p.photo, back.photo)
    }
}
