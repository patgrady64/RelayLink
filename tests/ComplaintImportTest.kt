import com.pgdevhouse.callerlens.data.complaintPack
private fun source(s: String): () -> java.io.InputStream = { s.byteInputStream() }
fun main() {
    val ftc = "Company Phone Number,Created Date,Subject,Recorded Message Or Robocall\r\n4105550142,2026-12-01,\"Sales, services\",Y\r\n(410) 555-0142,12/2/2026,\"Sales, services\",N\r\n"
    val pack = complaintPack(listOf(source(ftc)),10).toString(Charsets.UTF_8)
    check(pack.startsWith("CALLERLENS-PACK-1\tFTC\t"))
    check(pack.contains("+14105550142\t\tSales, services\t2\t2026-12-02\t1"))
    val fcc = "Caller ID Number,Date Received,Issue\n4105550142,2026-12-03T00:00:00,Unwanted Calls\n"
    check(complaintPack(listOf(source(fcc)),10).toString(Charsets.UTF_8).contains("+14105550142\t\tUnwanted Calls\t1\t2026-12-03\t0"))
    check(runCatching { complaintPack(listOf(source(ftc),source(fcc)),10) }.isFailure)
    check(runCatching { complaintPack(listOf(source("Consumer Phone Number,Subject\n4105550142,Sales")),10) }.isFailure)
    check(runCatching { complaintPack(listOf(source("Company Phone Number,Subject\n4105550142,\"unclosed")),10) }.isFailure)
    check(runCatching { complaintPack(listOf(source("Caller ID Number,Issue\n911,Spam")),10) }.isFailure)
    val issue = "caller_id_number,issue_date,issue\n4105550142,2026-12-03T00:00:00,Unwanted Calls\n"
    check(complaintPack(listOf(source(issue)),10,expectedSource=com.pgdevhouse.callerlens.data.DataSource.FCC).toString(Charsets.UTF_8).contains("2026-12-03"))
    check(runCatching { complaintPack(listOf(source(issue)),10,expectedSource=com.pgdevhouse.callerlens.data.DataSource.FTC) }.isFailure)
    check(runCatching { complaintPack(listOf(source(ftc)),10,maxRows=1) }.isFailure)
    println("10/10 CSV conversion tests passed (number normalization test double)")
}
