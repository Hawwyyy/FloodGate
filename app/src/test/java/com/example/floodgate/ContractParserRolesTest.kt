package com.example.floodgate

import com.example.floodgate.fleet.model.ContractParser
import com.example.floodgate.fleet.model.Role
import org.junit.Assert.*
import org.junit.Test

/** Roles, ownership and device requests parse exactly as stored. */
class ContractParserRolesTest {
    @Test fun legacyOperatorIsAReadOnlyUser() {
        assertEquals(Role.admin, ContractParser.role("admin"))
        assertEquals(Role.viewer, ContractParser.role("viewer"))
        assertEquals(Role.viewer, ContractParser.role("operator"))
        assertNull(ContractParser.role("owner"))
        assertEquals("Home Owner", Role.admin.label)
        assertEquals("User", Role.viewer.label)
        assertEquals(mapOf("a" to Role.admin, "b" to Role.viewer),
            ContractParser.roles(mapOf("a" to mapOf("role" to "admin"), "b" to mapOf("role" to "operator"), "c" to mapOf("role" to 3))))
    }

    @Test fun ownersAreOneUidPerDevice() {
        assertEquals(mapOf("floodgate_01" to "u1"), ContractParser.owners(mapOf("floodgate_01" to "u1", "bad" to mapOf("x" to 1))))
    }

    @Test fun requestsNeedAUidAndComeOldestFirst() {
        val r = ContractParser.requests(mapOf(
            "fg_aabbccddeeff" to mapOf("uid" to "d2", "email" to "fg@floodgate.local", "requestedAt" to 20L),
            "floodgate_01" to mapOf("uid" to "d1", "email" to "x@floodgate.local", "requestedAt" to 10L),
            "broken" to mapOf("email" to "nouid")))
        assertEquals(listOf("floodgate_01", "fg_aabbccddeeff"), r.map { it.deviceId })
    }
}
