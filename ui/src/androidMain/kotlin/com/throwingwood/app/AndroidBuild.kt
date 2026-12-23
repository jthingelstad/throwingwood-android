package com.throwingwood.app

/** Supplied by the application so Preview, self-built, debug and Play use their own flags. */
object AndroidBuild {
    var DEBUG = true
        private set
    var DEVELOPMENT = false
        private set
    var BETA = false
        private set
    lateinit var VERSION_NAME: String
        private set
    var VERSION_CODE = 0
        private set

    fun configure(debug: Boolean, beta: Boolean, name: String, code: Int, development:Boolean=false) {
        DEVELOPMENT = debug && development
        DEBUG = debug
        BETA = beta
        VERSION_NAME = name
        VERSION_CODE = code
    }
}
