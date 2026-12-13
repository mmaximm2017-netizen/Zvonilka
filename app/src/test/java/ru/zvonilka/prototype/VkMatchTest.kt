package ru.zvonilka.prototype

import org.junit.Assert.*
import org.junit.Test

class VkMatchTest {
    private val friend = VkFriend(1,"Пётр Иванов",null)
    private val person = PersonRecord(2,"иванов  ПЕТР",listOf("100"))
    @Test fun uniqueOnly() {
        assertEquals(person,vkPairs(listOf(friend),listOf(person))[1L])
        assertTrue(vkPairs(listOf(friend,friend.copy(id=3)),listOf(person)).isEmpty())
        assertTrue(vkPairs(listOf(friend),listOf(person,person.copy(id=4))).isEmpty())
        assertTrue(vkPairs(listOf(friend.copy(name="Петя")),listOf(person.copy(name="Петя"))).isEmpty())
    }
    @Test fun strictPhotoUrls() {
        assertTrue(vkPhotoUrl("https://sun1.userapi.com/picture"))
        assertFalse(vkPhotoUrl("http://sun1.userapi.com/picture"))
        assertFalse(vkPhotoUrl("https://userapi.com.example.org/test"))
        assertFalse(vkPhotoUrl("https://eviluserapi.com/test"))
        assertFalse(vkPhotoUrl("https://userapi.com@localhost/test"))
    }
}
