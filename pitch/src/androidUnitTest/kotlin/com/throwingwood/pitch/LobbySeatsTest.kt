package com.throwingwood.pitch

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** Who sits where in the lobby, as the web's `seatPlan`. */
class LobbySeatsTest {
    private fun plan(a:List<String>,b:List<String>,sides:Int=1,unseated:Boolean=false)=LobbySeats.plan(mapOf("A" to a,"B" to b),sides,unseated)

    @Test fun anEmptySideIsABotsAndHoldsUpNobody() {
        val p=plan(listOf("me"),emptyList())
        assertEquals(listOf("me"),p.seats["A"])
        assertEquals(listOf(null),p.seats["B"])
        assertEquals(0,p.open)
        assertEquals(listOf("B"),p.empty)
    }
    @Test fun aSideOfTwoWaitsForItsSecond() {
        val p=plan(listOf("me"),listOf("you","friend"),2)
        assertEquals(listOf("me",null),p.seats["A"])
        assertEquals(1,p.open)
        assertEquals(emptyList<String>(),p.empty)
    }
    @Test fun somebodyWithNoSeatAlwaysHasOneToTap() {
        assertEquals(listOf("a",null),plan(listOf("a"),listOf("b"),unseated=true).seats["A"])
        assertEquals(0,plan(listOf("a"),listOf("b"),unseated=true).open)
        val six=List(6) {"p$it"}
        assertEquals(six,plan(six,emptyList(),6,true).seats["A"])
    }
    @Test fun sidesAreOneOfTheFour() {
        assertEquals(1,LobbySeats.sidesOf(JSONObject()))
        assertEquals(3,LobbySeats.sidesOf(JSONObject().put("sides",3)))
        assertEquals(1,LobbySeats.sidesOf(JSONObject().put("sides",5)))
    }
    @Test fun aShuffleKeepsEveryoneAndTheSizes() {
        val dealt=LobbySeats.shuffled(mapOf("A" to listOf("a","b","c"),"B" to listOf("d")),Random(4))
        assertEquals(3,dealt.getValue("A").size)
        assertEquals(setOf("a","b","c","d"),dealt.values.flatten().toSet())
    }
}
