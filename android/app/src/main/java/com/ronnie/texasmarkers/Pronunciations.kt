package com.ronnie.texasmarkers

/**
 * Texas names the voice reads the way they're spelled, respelled the way Texans say them.
 * Applied only to what's spoken: the car screen still shows "Bexar". Add to this list as you
 * hear more; each entry is a whole, capitalized word or phrase.
 */
object Pronunciations {
    private val RESPELL = linkedMapOf(
        "Bexar" to "Bear",
        "Nacogdoches" to "Nack-uh-doe-chis",
        "Natchitoches" to "Nack-uh-tush",
        "Refugio" to "Reh-fury-oh",
        "Burnet" to "Burn-it",
        "Palestine" to "Pal-uh-steen",
        "Boerne" to "Bernie",
        "Mexia" to "Muh-hay-uh",
        "Gruene" to "Green",
        "Manchaca" to "Man-shack",
        "Pedernales" to "Perd-nal-ess",
        "Leakey" to "Lay-key",
        "Humble" to "Umble",
        "Seguin" to "Seh-geen",
        "Buda" to "Byoo-duh",
        "Salado" to "Suh-lay-doe",
        "Uvalde" to "You-val-dee",
        "Pflugerville" to "Flooger-ville",
        "Nueces" to "New-ay-sis",
        "Quitaque" to "Kitty-kway",
        "Kosse" to "Kossy",
        "Iraan" to "Ira-ann",
        "Weimar" to "Why-mer",
        "Braunfels" to "Brawn-fells",
        "Ysleta" to "Iz-let-uh",
        "Tehuacana" to "Tuh-wah-kuh-nuh",
        "Anahuac" to "Anna-whack",
        "Cuero" to "Kwair-oh",
        "Lavaca" to "Luh-vack-uh",
        "Brazos" to "Brazz-us",
        "Llano" to "Lan-oh",
        "Pecos" to "Pay-cuss",
        "Amarillo" to "Am-uh-rillo",
        "Helotes" to "Hell-oh-tis",
        "Tejas" to "Tay-hahs",
        "Tejano" to "Teh-hah-no",
        "Coahuila" to "Kwah-wee-luh",
        "Tawakoni" to "Tuh-wah-kuh-nee",
        "Elgin" to "Ell-ghin",
    )

    private val pattern = Regex("\\b(" + RESPELL.keys.joinToString("|") { Regex.escape(it) } + ")\\b")

    fun apply(text: String): String = pattern.replace(text) { RESPELL[it.value] ?: it.value }
}
