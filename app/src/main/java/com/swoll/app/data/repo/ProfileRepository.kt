package com.swoll.app.data.repo

import com.swoll.app.data.db.LocationEquipmentEntity
import com.swoll.app.data.db.SwollDatabase
import com.swoll.app.data.db.UserProfileEntity
import com.swoll.app.domain.Equipment
import com.swoll.app.domain.EquipmentDefaults
import com.swoll.app.domain.Location
import com.swoll.app.domain.Units
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull

class ProfileRepository(private val db: SwollDatabase) {

    fun observe(): Flow<UserProfileEntity> = db.profile().observe().filterNotNull()

    suspend fun get(): UserProfileEntity = db.profile().get() ?: UserProfileEntity().also { db.profile().upsert(it) }

    suspend fun update(transform: (UserProfileEntity) -> UserProfileEntity): UserProfileEntity {
        val next = transform(get()).copy(updatedAt = System.currentTimeMillis())
        db.profile().upsert(next)
        return next
    }

    suspend fun setLocation(location: Location) = update { it.copy(currentLocation = location) }
    suspend fun setUnits(units: Units) = update { it.copy(units = units) }

    suspend fun equipment(location: Location): Set<Equipment> =
        db.profile().locationEquipment().firstOrNull { it.location == location }?.equipment
            ?: EquipmentDefaults.forLocation(location)

    fun observeEquipment(): Flow<List<LocationEquipmentEntity>> = db.profile().observeLocationEquipment()

    suspend fun setEquipment(location: Location, equipment: Set<Equipment>) {
        db.profile().upsertLocationEquipment(
            listOf(LocationEquipmentEntity(id = location.name, location = location, equipment = equipment)),
        )
    }
}
