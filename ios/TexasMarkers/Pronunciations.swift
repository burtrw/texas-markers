import Foundation

/// Texas names the voice reads the way they're spelled, respelled the way Texans say them.
/// Applied only to what's spoken: the screen still shows "Bexar". Add to this list as you
/// hear more; each entry is a whole, capitalized word or phrase. (Same list as the Android app's
/// Pronunciations.kt; the two voices differ, so tune each by ear.)
enum Pronunciations {
    private static let respell: [(String, String)] = [
        ("Bexar", "Bear"),
        ("Nacogdoches", "Nack-uh-doe-chis"),
        ("Natchitoches", "Nack-uh-tush"),
        ("Refugio", "Reh-fury-oh"),
        ("Burnet", "Burn-it"),
        ("Palestine", "Pal-uh-steen"),
        ("Boerne", "Bernie"),
        ("Mexia", "Muh-hay-uh"),
        ("Gruene", "Green"),
        ("Manchaca", "Man-shack"),
        ("Pedernales", "Perd-nal-ess"),
        ("Leakey", "Lay-key"),
        ("Humble", "Umble"),
        ("Seguin", "Seh-geen"),
        ("Buda", "Byoo-duh"),
        ("Salado", "Suh-lay-doe"),
        ("Uvalde", "You-val-dee"),
        ("Pflugerville", "Flooger-ville"),
        ("Nueces", "New-ay-sis"),
        ("Quitaque", "Kitty-kway"),
        ("Kosse", "Kossy"),
        ("Iraan", "Ira-ann"),
        ("Weimar", "Why-mer"),
        ("Braunfels", "Brawn-fells"),
        ("Ysleta", "Iz-let-uh"),
        ("Tehuacana", "Tuh-wah-kuh-nuh"),
        ("Anahuac", "Anna-whack"),
        ("Cuero", "Kwair-oh"),
        ("Lavaca", "Luh-vack-uh"),
        ("Brazos", "Brazz-us"),
        ("Llano", "Lan-oh"),
        ("Pecos", "Pay-cuss"),
        ("Amarillo", "Am-uh-rillo"),
        ("Helotes", "Hell-oh-tis"),
        ("Tejas", "Tay-hahs"),
        ("Tejano", "Teh-hah-no"),
        ("Coahuila", "Kwah-wee-luh"),
        ("Tawakoni", "Tuh-wah-kuh-nee"),
        ("Elgin", "Ell-ghin"),
    ]

    private static let lookup = Dictionary(uniqueKeysWithValues: respell)
    private static let pattern = try! NSRegularExpression(
        pattern: "\\b(" + respell.map { NSRegularExpression.escapedPattern(for: $0.0) }.joined(separator: "|") + ")\\b"
    )

    static func apply(_ text: String) -> String {
        let ns = text as NSString
        var out = ""
        var at = 0
        for m in pattern.matches(in: text, range: NSRange(location: 0, length: ns.length)) {
            out += ns.substring(with: NSRange(location: at, length: m.range.location - at))
            let word = ns.substring(with: m.range)
            out += lookup[word] ?? word
            at = m.range.location + m.range.length
        }
        return out + ns.substring(from: at)
    }
}
