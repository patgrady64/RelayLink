package com.pgdevhouse.callerlens.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.util.Locale

private const val FTC_PAGE = "https://www.ftc.gov/policy-notices/open-government/data-sets/do-not-call-data"
private const val FCC_CSV = "https://opendata.fcc.gov/resource/vakf-fz8e.csv"
private const val MIB = 1024L * 1024
// Static public regional extracts, not an Overpass backend. No caller number is sent.
data class OsmRegion(val label: String, val slug: String)
val osmRegions = listOf("Maryland", "District of Columbia", "Delaware", "Rhode Island", "Vermont", "New Hampshire", "Connecticut", "New Jersey", "Maine", "West Virginia").map { OsmRegion(it,it.lowercase(Locale.ROOT).replace(' ','-')) }
private val allowedHosts = setOf("www.ftc.gov","opendata.fcc.gov","download.geofabrik.de")
private fun query(s: String) = URLEncoder.encode(s,"UTF-8")

private fun <T> fetch(url: String, limit: Long, checkpoint: () -> Unit, progress: (Long,Long)->Unit = { _,_ -> }, redirects: Int = 0, consume: (InputStream)->T): T {
    val uri=URL(url); require(uri.protocol=="https" && uri.host in allowedHosts && uri.port in listOf(-1,443))
    val conn=uri.openConnection() as HttpURLConnection
    try {
        conn.instanceFollowRedirects=false; conn.connectTimeout=20_000; conn.readTimeout=45_000
        conn.setRequestProperty("User-Agent","RelayLink/0.5.1 (public dataset download)")
        conn.setRequestProperty("Accept-Encoding","identity")
        val code=conn.responseCode
        if(code in listOf(301,302,303,307,308)) {
            require(redirects<3) { "Too many redirects" }
            val destination=URL(uri,conn.getHeaderField("Location") ?: error("Missing redirect location"))
            require(destination.protocol=="https" && destination.host==uri.host && destination.port in listOf(-1,443)) { "Unexpected download redirect" }
            conn.disconnect(); return fetch(destination.toString(),limit,checkpoint,progress,redirects+1,consume)
        }
        require(code==200) { "Source returned HTTP $code. Try again later or import manually." }
        val expected=conn.contentLengthLong; require(expected<=limit) { "Download is larger than the allowed limit" }
        var count=0L; var last=0L
        val stream=object:FilterInputStream(conn.inputStream) {
            private fun record(n:Int) { if(n>0) { count+=n; require(count<=limit) { "Download exceeded allowed size" }; if(count-last>=128*1024) { checkpoint();progress(count,expected);last=count } } }
            override fun read():Int { val v=`in`.read();record(if(v<0) 0 else 1);return v }
            override fun read(b:ByteArray,off:Int,len:Int):Int { val n=`in`.read(b,off,len);record(n);return n }
        }
        val result=stream.use(consume)
        checkpoint(); if(expected>=0) require(count==expected) { "Incomplete download" }
        progress(count,expected); return result
    } finally { conn.disconnect() }
}
private fun readBytes(input:InputStream):ByteArray { val out=ByteArrayOutputStream();input.copyTo(out);return out.toByteArray() }

suspend fun downloadLookupPack(context:Context, source:DataSource, region:OsmRegion, maxMiB:Int, progress:(String)->Unit):PackInfo = withContext(Dispatchers.IO) {
    val job=currentCoroutineContext(); val checkpoint={job.ensureActive()}
    val pack = when(source) {
        DataSource.FTC -> {
            progress("Finding recent FTC releases…")
            val html=fetch(FTC_PAGE,4*MIB,checkpoint,consume=::readBytes).toString(Charsets.UTF_8)
            val paths=Regex("/sites/default/files/DNC_Complaint_Numbers_\\d{4}-\\d{2}-\\d{2}\\.csv",RegexOption.IGNORE_CASE).findAll(html).map { it.value }.distinct().sortedDescending().take(7).toList()
            require(paths.isNotEmpty()) { "No FTC CSV releases found. Use manual import." }
            val files=mutableListOf<java.io.File>()
            try {
                paths.forEachIndexed { i,path ->
                    checkpoint();progress("Downloading FTC file ${i+1} of ${paths.size}…")
                    val file=java.io.File.createTempFile("ftc-",".csv",context.cacheDir);files.add(file)
                    fetch("https://www.ftc.gov$path",8*MIB,checkpoint) { input -> file.outputStream().use { input.copyTo(it) } }
                }
                progress("Indexing ${paths.size} FTC releases…")
                complaintPack(files.map { file -> { file.inputStream() } },maxMiB,expectedSource=DataSource.FTC,checkpoint=checkpoint)
            } finally { files.forEach { it.delete() } }
        }
        DataSource.FCC -> {
            val start=LocalDate.now().minusDays(30)
            val url=FCC_CSV+"?\$select="+query("caller_id_number,issue_date,issue")+"&\$where="+query("issue_date >= '${start}T00:00:00' AND caller_id_number IS NOT NULL")+"&\$order="+query("issue_date DESC,:id")+"&\$limit=100001"
            val file=java.io.File.createTempFile("fcc-",".csv",context.cacheDir)
            try {
                progress("Downloading FCC complaints from the last 30 days…")
                fetch(url,25*MIB,checkpoint,{ n,_ -> progress("Downloading FCC · ${n/MIB} MB") }) { input -> file.outputStream().use { input.copyTo(it) } }
                progress("Indexing FCC reports…")
                complaintPack(listOf({file.inputStream()}),maxMiB,expectedSource=DataSource.FCC,maxRows=100000,checkpoint=checkpoint)
            } finally {file.delete()}
        }
        DataSource.OSM -> {
            require(region in osmRegions)
            progress("Downloading and indexing ${region.label}…")
            fetch("https://download.geofabrik.de/north-america/us/${region.slug}-latest.osm.pbf",350*MIB,checkpoint,{n,total -> progress("${region.label} · ${n/MIB} MB"+if(total>0) " / ${total/MIB} MB" else "")}) { input ->
                osmDirectoryPack(input,"${region.label}, Geofabrik OSM extract downloaded ${LocalDate.now()}",maxMiB,checkpoint)
            }
        }
    }
    checkpoint();progress("Installing offline data…")
    DeepLookupStore(context).use { store -> pack.inputStream().use { store.importPack(it,maxMiB,checkpoint) } }
}
