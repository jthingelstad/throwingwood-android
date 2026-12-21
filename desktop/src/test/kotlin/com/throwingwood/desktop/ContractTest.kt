package com.throwingwood.desktop

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.test.*

/**
 * The web's shared cases that need the engine (social-contract.json `seats` and `mixed`,
 * solo-3.3-seed22.json), as scripts/vendor.py installs them: the same the web and the Apple
 * apps test.
 */
class ContractTest {
    private fun json(name:String)=JSONObject(checkNotNull(javaClass.getResourceAsStream(name)).bufferedReader().use { it.readText() })

    @Test fun whoMayActAndWhichEngineAPitchPlaysAreTheWebs() {
        val f=json("/social-contract.json")
        EngineCatalog().use { catalog->
            val e=catalog.engine()
            val seats=f.child("seats")
            val allowed=seats.child("allowed")
            for(me in allowed.keys()) assertEquals(allowed.getBoolean(me),
                e.call("pitch.mayAct",obj("ctx" to seats.child("ctx"),"need" to seats.child("need"),"me" to me)).opt("value")==true,me)
            assertEquals(f.str("engine"),e.call("pitch.engineFor",f.child("mixed")).child("value").str("engine"))
        }
    }

    @Test fun theWebsSoloMatchEndsTheSameHere() {
        val f=json("/solo-3.3-seed22.json")
        val end=f.child("end")
        EngineCatalog().use { catalog->
            val e=catalog.engine("3.3")
            // the start the api keeps is the engine's snapshot before the first action
            e.call("restore",obj("snap" to f.str("start")))
            for(step in f.getJSONArray("log").objects()) e.call("apply",step.child("a"))
            assertEquals(end.str("hash"),e.call("hash").str("hash"))
        }
    }
}
