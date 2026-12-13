package ru.zvonilka.prototype

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],application=android.app.Application::class)
class TelegramContactsTest {
    private val user=TgPerson(1,"Test","79990000001",1,2,3)
    private val person=PersonRecord(2,"Друг",listOf("8 (999) 000-00-01"))
    @Test fun changedPhotoOrContactIsDetectable() {
        assertNotEquals(identity(person),identity(person.copy(numbers=listOf("79990000002"))))
        assertNotEquals(digest(byteArrayOf(1)),digest(byteArrayOf(2)))
        assertEquals(identity(person),identity(person.copy(photo=byteArrayOf(3))))
    }
    @Test fun startupDoesNotRequireTelegram() {
        val c=Robolectric.buildActivity(TelegramPhotosActivity::class.java).create()
        assertFalse(c.get().isFinishing)
        c.destroy()
    }
    @Test fun matchesOnlyUnambiguousFullNumbers() {
        assertEquals(person,pairs(listOf(user),listOf(person))[1L])
        assertTrue(pairs(listOf(user),listOf(person,person.copy(id=4))).isEmpty())
        assertTrue(pairs(listOf(user.copy(phone="")),listOf(person)).isEmpty())
        assertTrue(pairs(listOf(user,user.copy(id=9)),listOf(person)).isEmpty())
        assertTrue(pairs(listOf(user,user.copy(id=8,phone="79990000002")),listOf(person.copy(numbers=person.numbers+"79990000002"))).isEmpty())
        assertNull(phoneKey("123"))
        assertNull(phoneKey("79990000001 доб. 34"))
        assertFalse(person.copy(readOnly=true).editablePhoto)
    }
}
