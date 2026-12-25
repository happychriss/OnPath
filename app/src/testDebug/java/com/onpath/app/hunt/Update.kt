package com.onpath.app.hunt

import com.onpath.app.update.UpdateTrailTest
import org.junit.Before
import org.robolectric.annotation.LooperMode

/** FileProvider remembers the first app's folder for the whole process; a repeated test has a new app each time. */
abstract class Fresh : UpdateTrailTest() {
    @Before fun forgetTheFolder() {
        val f = androidx.core.content.FileProvider::class.java.declaredFields.single { java.lang.reflect.Modifier.isStatic(it.modifiers) && Map::class.java.isAssignableFrom(it.type) }
        f.isAccessible = true
        (f.get(null) as MutableMap<*, *>).let { synchronized(it) { it.clear() } }
    }
}

class New00Test : Fresh()
class New01Test : Fresh()
class New02Test : Fresh()
class New03Test : Fresh()
class New04Test : Fresh()
class New05Test : Fresh()
class New06Test : Fresh()
class New07Test : Fresh()
class New08Test : Fresh()
class New09Test : Fresh()
class New10Test : Fresh()
class New11Test : Fresh()
class New12Test : Fresh()
class New13Test : Fresh()
class New14Test : Fresh()
class New15Test : Fresh()
class New16Test : Fresh()
class New17Test : Fresh()
class New18Test : Fresh()
class New19Test : Fresh()
class New20Test : Fresh()
class New21Test : Fresh()
class New22Test : Fresh()
class New23Test : Fresh()
class New24Test : Fresh()
class New25Test : Fresh()
class New26Test : Fresh()
class New27Test : Fresh()
class New28Test : Fresh()
class New29Test : Fresh()
class New30Test : Fresh()
class New31Test : Fresh()
class New32Test : Fresh()
class New33Test : Fresh()
class New34Test : Fresh()
class New35Test : Fresh()
class New36Test : Fresh()
class New37Test : Fresh()
class New38Test : Fresh()
class New39Test : Fresh()
@LooperMode(LooperMode.Mode.LEGACY) class Old00Test : UpdateTrailTest()
@LooperMode(LooperMode.Mode.LEGACY) class Old01Test : UpdateTrailTest()
@LooperMode(LooperMode.Mode.LEGACY) class Old02Test : UpdateTrailTest()
@LooperMode(LooperMode.Mode.LEGACY) class Old03Test : UpdateTrailTest()
