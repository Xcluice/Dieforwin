package com.xcluice.dieforwin.game

enum class WeaponType(
    val id: Int,
    val displayName: String,
    val shortName: String,
    val damage: Float,
    val fireInterval: Float,
    val magSize: Int,
    val reserveMax: Int,
    val reloadTime: Float,
    val pellets: Int,
    val spreadRad: Float,
    val adsSpreadRad: Float,
    val range: Float,
    val recoilPitch: Float,
    val adsFov: Float,
    val automatic: Boolean,
    val isSniperScope: Boolean
) {
    RIFLE(
        id = 0,
        displayName = "AK-47 ASSAULT RIFLE",
        shortName = "AK-47",
        damage = 22f,
        fireInterval = 0.115f,
        magSize = 30,
        reserveMax = 120,
        reloadTime = 1.65f,
        pellets = 1,
        spreadRad = 0.013f,
        adsSpreadRad = 0.0025f,
        range = 65f,
        recoilPitch = 0.0055f,
        adsFov = 46f,
        automatic = true,
        isSniperScope = false
    ),
    SHOTGUN(
        id = 1,
        displayName = "M870 PUMP SHOTGUN",
        shortName = "M870",
        damage = 16f,
        fireInterval = 0.72f,
        magSize = 6,
        reserveMax = 30,
        reloadTime = 2.0f,
        pellets = 7,
        spreadRad = 0.068f,
        adsSpreadRad = 0.042f,
        range = 24f,
        recoilPitch = 0.024f,
        adsFov = 54f,
        automatic = false,
        isSniperScope = false
    ),
    SNIPER(
        id = 2,
        displayName = "AWP .338 SNIPER",
        shortName = "AWP",
        damage = 82f,
        fireInterval = 1.10f,
        magSize = 5,
        reserveMax = 20,
        reloadTime = 2.2f,
        pellets = 1,
        spreadRad = 0.018f,
        adsSpreadRad = 0.0005f,
        range = 95f,
        recoilPitch = 0.028f,
        adsFov = 22f,
        automatic = false,
        isSniperScope = true
    ),
    PISTOL(
        id = 3,
        displayName = "USP-45 TACTICAL",
        shortName = "USP-45",
        damage = 26f,
        fireInterval = 0.24f,
        magSize = 12,
        reserveMax = 60,
        reloadTime = 1.15f,
        pellets = 1,
        spreadRad = 0.011f,
        adsSpreadRad = 0.0035f,
        range = 42f,
        recoilPitch = 0.007f,
        adsFov = 52f,
        automatic = false,
        isSniperScope = false
    )
}

data class WeaponSlot(
    var type: WeaponType,
    var ammoInMag: Int = type.magSize,
    var ammoReserve: Int = type.reserveMax
) {
    fun refill() {
        ammoInMag = type.magSize
        ammoReserve = type.reserveMax
    }
}
