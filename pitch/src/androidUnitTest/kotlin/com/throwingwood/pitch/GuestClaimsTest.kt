package com.throwingwood.pitch

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/** A guest's pitch games, kept until somebody signs in here (the web's src/net/guest-games.js). */
class GuestClaimsTest {
    private val map=mutableMapOf<String,String>()
    private val claims=GuestClaims(object:Credentials {
        override fun read(key:String)=map[key]
        override fun put(key:String,value:String?) { if(value==null)map.remove(key) else map[key]=value }
    })
    private val sent=mutableListOf<JSONObject>()
    private fun n()=sent.map { it.getInt("n") }
    private fun refusal(code:String,status:Int)=Refusal(status,JSONObject().put("error",code))

    @Test fun everyGameIsClaimedNotOnlyTheLast()=runBlocking {
        for(n in 1..10)claims.keep("abcdefgh",n,"proof-$n")
        claims.keep("abcdefgh",10,"proof-10")
        assertEquals(8,claims.send("me") { sent+=it })
        assertEquals((10 downTo 3).toList(),n())
        assertEquals("me",sent.first().getString("forAccount"))
        assertEquals(0,claims.send("me") { sent+=it })
    }

    @Test fun aRefusedClaimIsNotSentAgainAndALostOneIs()=runBlocking {
        for(n in 1..3)claims.keep("abcdefgh",n,"proof")
        claims.send("me") { sent+=it
            when(it.getInt("n")) { 3->throw refusal("claimed",409); 2->throw IOException("no signal") }
        }
        assertEquals(listOf(3,2,1),n())
        sent.clear()
        claims.send("me") { sent+=it }
        assertEquals(listOf(2),n())
    }

    @Test fun anUnfinishedClaimStaysTheFirstAccounts()=runBlocking {
        claims.keep("abcdefgh",1,"proof")
        claims.send("me") { throw IOException("no signal") }
        claims.send("another") { sent+=it }
        assertTrue(sent.isEmpty())
        claims.send("me") { sent+=it }
        assertEquals(listOf(1),n())
    }

    @Test fun theOneKeptByAnEarlierVersionIsStillClaimed()=runBlocking {
        map["claim"]=JSONObject().put("pitch","abcdefgh").put("n",7).put("proof","old").toString()
        claims.keep("abcdefgh",8,"new")
        claims.send("me") { sent+=it }
        assertEquals(listOf(8,7),n())
        assertNull(map["claim"])
    }

    @Test fun signedOutMeanwhileKeepsThem()=runBlocking {
        claims.keep("abcdefgh",1,"proof")
        assertTrue(runCatching { claims.send("me") { throw refusal("signed-out",401) } }.isFailure)
        claims.send("me") { sent+=it }
        assertEquals(1,sent.size)
    }
}
