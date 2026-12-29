import com.pgdevhouse.callerlens.data.DialSearch

fun main() {
    val tests = listOf(
        "Full name prefix" to DialSearch.matches("John Smith", "4105550100", "5646"),
        "Surname prefix" to DialSearch.matches("John Smith", "4105550100", "76484"),
        "Full name ignores spaces" to DialSearch.matches("John Smith", "4105550100", "564676484"),
        "Partial number" to DialSearch.matches("John Smith", "(410) 555-0100", "55501"),
        "Plus number" to DialSearch.matches("John Smith", "+1 410 555 0100", "+1410"),
        "Diacritics" to DialSearch.matches("José García", "4105550100", "5673"),
        "Case and punctuation" to (DialSearch.encode("Anne-Marie") == "266362743"),
        "Empty query" to !DialSearch.matches("John Smith", "4105550100", ""),
        "No matching digits" to !DialSearch.matches("John Smith", "4105550100", "9999"),
        "Service code ignored" to !DialSearch.matches("John Smith", "4105550100", "*#"),
        "Plus alone ignored" to !DialSearch.matches("John Smith", "4105550100", "+"),
        "Plus is not a name search" to !DialSearch.matches("John Smith", "4105550100", "+5646")
    )
    tests.forEach { (name, pass) -> check(pass) { "FAILED: $name" }; println("PASS: $name") }
    println("${tests.size} tests passed")
}
