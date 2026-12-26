package com.throwingwood.pitch

import com.throwingwood.engine.*
import org.json.JSONObject

/** The address is right and nobody plays by it: [EmailAccount.create] makes the player, once, with this proof. */
class NewPlayer internal constructor(val address:String,internal val proof:String):Exception("no-player")

/** Signing in by email, the calls the web makes (its src/net/account.js). An answer has `account`, and `made` for a new one. */
class EmailAccount(private val api:Transport) {
    /** [language] is this screen's: the mail's, for an address the api keeps none for. */
    suspend fun start(email:String,newsletter:Boolean,language:String) {
        api.send("account/start","POST",obj("email" to email.trim(),"newsletter" to newsletter,"intent" to "existing","language" to language))
    }
    suspend fun verify(email:String,code:String):JSONObject=try {
        api.send("account/verify","POST",obj("email" to email.trim(),"code" to code,"intent" to "existing"))
    } catch(e:Refusal) {
        val proof=e.payload.str("proof")
        if(e.status!=409 || e.message!="no-player" || proof.isBlank())throw e
        throw NewPlayer(email.trim(),proof)
    }
    suspend fun create(choice:NewPlayer):JSONObject=
        api.send("account/create","POST",obj("email" to choice.address,"proof" to choice.proof))

    companion object {
        private val EMAIL=Regex("""[^\s@]{1,64}@[^\s@]+\.[^\s@.]{2,}""")
        /** An address worth sending a code to; the api checks again. */
        fun valid(email:String)=email.trim().let {it.length<=254 && EMAIL.matches(it)}
    }
}
