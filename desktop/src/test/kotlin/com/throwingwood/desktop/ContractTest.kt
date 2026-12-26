package com.throwingwood.desktop

import com.throwingwood.engine.*
import org.json.JSONObject
import kotlin.test.*

/**
 * The web's shared cases that need the engine (social-contract.json `seats` and `mixed`),
 * as scripts/vendor.py installs them: the same the web and the Apple apps test.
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
}
