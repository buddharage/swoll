package com.swoll.app.data

import com.swoll.app.data.db.UserProfileEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ProfileAgeTest {
    @Test fun ageComesFromDateOfBirth() {
        val dob = LocalDate.now().minusYears(30).plusDays(1)
        assertEquals(29, UserProfileEntity(birthDate = dob.toString()).age)
    }

    @Test fun dateOfBirthWinsOverOldBirthYear() {
        val dob = LocalDate.now().minusYears(40)
        assertEquals(40, UserProfileEntity(birthDate = dob.toString(), birthYear = 2000).age)
    }

    @Test fun fallsBackToBirthYearFrom040() {
        assertEquals(10, UserProfileEntity(birthYear = LocalDate.now().year - 10).age)
    }

    @Test fun noAgeWithoutEither() = assertNull(UserProfileEntity().age)
}
