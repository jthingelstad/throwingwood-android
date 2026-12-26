package com.throwingwood.pitch

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

/** What this phone tells the api about its notifications (API.md "Watch a pitch", "Your turn"). */
class PushDeviceTest {
    private class Kept(vararg pairs:Pair<String,String>):Credentials {
        val map=mutableMapOf(*pairs)
        override fun read(key:String)=map[key]
        override fun put(key:String,value:String?) { if(value==null)map.remove(key) else map[key]=value }
    }
    private val sent=mutableListOf<Triple<String,String,JSONObject>>()
    private fun device(kept:Kept,during:()->Unit={})=PushDevice(kept) { path,method,body->
        sent+=Triple(path,method,body);during()
    }

    @Test fun aPhoneRegisteredBeforeFourSaysItTakesTurnNoticesOnce()=runBlocking {
        val kept=Kept("push" to "old-token")
        device(kept).renew(allowed=true)
        val (path,method,body)=sent.single()
        assertEquals("account/device",path)
        assertEquals("PUT",method)
        assertEquals("old-token",body.getString("token"))
        assertTrue(body.getBoolean("modeTurns"))
        // the next start, a new object over the same store: nothing more to say
        device(kept).renew(allowed=true)
        assertEquals(1,sent.size)
    }

    @Test fun nothingIsRenewedWithoutATokenOrPermission()=runBlocking {
        device(Kept()).renew(allowed=true)
        device(Kept("push" to "old-token")).renew(allowed=false)
        assertTrue(sent.isEmpty())
    }

    @Test fun aFailedRenewalIsTriedAgain()=runBlocking {
        val kept=Kept("push" to "old-token")
        assertTrue(runCatching { device(kept) { error("no signal") }.renew(true) }.isFailure)
        device(kept).renew(true)
        assertEquals(2,sent.size)
    }

    @Test fun turningAlertsOffDuringARenewalLeavesThemOff()=runBlocking {
        val kept=Kept("push" to "old-token")
        device(kept) { kept.put("push",null) }.renew(true)
        assertNull(kept.read("push"))
        assertNull(kept.read("push-turns"))
    }

    @Test fun aNewTokenTakesTheOldOnesPlace()=runBlocking {
        val kept=Kept("push" to "old-token")
        device(kept).replace("new-token")
        assertEquals(listOf("PUT" to "new-token","DELETE" to "old-token"),sent.map { it.second to it.third.getString("token") })
        assertTrue(sent.first().third.getBoolean("modeTurns"))
        assertEquals("new-token",kept.read("push"))
        device(kept).renew(true)
        assertEquals(2,sent.size)
    }

    @Test fun turnNoticesAreOnOnlyWhereTheyCanArrive() {
        val phone=device(Kept("push" to "token"))
        assertTrue(phone.turnsOn(account=true,allowed=true))
        assertFalse(phone.turnsOn(account=false,allowed=true))
        assertFalse(phone.turnsOn(account=true,allowed=false))
        assertFalse(device(Kept()).turnsOn(account=true,allowed=true))
    }
}
