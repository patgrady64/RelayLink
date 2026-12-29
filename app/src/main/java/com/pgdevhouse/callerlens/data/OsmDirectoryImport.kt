package com.pgdevhouse.callerlens.data

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.InputStream
import java.util.zip.InflaterInputStream

// Minimal bounded OSM PBF reader: only public organization tags are extracted.
// Format: https://wiki.openstreetmap.org/wiki/PBF_Format (raw and zlib blobs).
private class Proto(private val data: ByteArray) {
    private var pos = 0
    val more get() = pos < data.size
    fun varint(): Long {
        var v = 0L
        for (shift in 0..63 step 7) {
            require(more) { "Truncated PBF field" }
            val b = data[pos++].toInt() and 255
            require(shift != 63 || b <= 1) { "Invalid PBF integer" }
            v = v or ((b and 127).toLong() shl shift)
            if (b < 128) return v
        }
        error("Invalid PBF integer")
    }
    fun bytes(): ByteArray { val size = varint(); require(size >= 0 && size <= data.size - pos); val end = pos + size.toInt(); return data.copyOfRange(pos,end).also { pos = end } }
    fun skip(wire: Int) { when(wire) { 0 -> varint(); 2 -> { val n = varint(); require(n >= 0 && n <= data.size - pos); pos += n.toInt() }; 1,5 -> { val n = if(wire==1) 8 else 4; require(n <= data.size-pos); pos += n }; else -> error("Unsupported PBF field") } }
    fun fields(action: (Int,Int,Proto)->Unit) { while(more) { val tag = varint(); require(tag > 0); action((tag ushr 3).toInt(), (tag and 7).toInt(), this) } }
}
private fun Proto.ints(wire: Int, dest: MutableList<Int>) {
    fun add(n: Long) { require(n in 0..Int.MAX_VALUE.toLong()); dest.add(n.toInt()) }
    when(wire) { 0 -> add(varint()); 2 -> { val p = Proto(bytes()); while(p.more) add(p.varint()) }; else -> error("Bad PBF tag list") }
}
private fun text(b: ByteArray) = b.toString(Charsets.UTF_8)
private fun cleanOsm(s: String) = s.replace(Regex("\\s+")," ").trim().take(200)
private val categoryTags = listOf("shop","amenity","office","healthcare","tourism","craft","leisure")
private val wantedTags = (categoryTags + listOf("name","phone","contact:phone","access")).toSet()

/** Does not retain coordinates, personal address records, or any tags other than name/category/phone. */
fun osmDirectoryPack(input: InputStream, coverage: String, maxMiB: Int, onBlock: () -> Unit = {}): ByteArray {
    require(maxMiB in listOf(10,25,50,100))
    val out = ByteArrayOutputStream(); val seen = HashSet<String>()
    fun line(s: String) { out.write((s+"\n").toByteArray(Charsets.UTF_8)); require(out.size() <= maxMiB*1024L*1024) { "Directory exceeds configured import limit" } }
    line("CALLERLENS-PACK-1\tOSM\t${cleanOsm(coverage)}")
    fun emit(tags: Map<String,String>) {
        if (tags["name"].isNullOrBlank() || (tags["phone"].isNullOrBlank() && tags["contact:phone"].isNullOrBlank()) || tags["access"] == "private") return
        val name = cleanOsm(tags.getValue("name")); if(name.isBlank()) return
        val category = categoryTags.firstNotNullOfOrNull { k -> tags[k]?.takeIf { it.isNotBlank() && it != "no" }?.let { "$k: $it" } } ?: return
        for (raw in listOf(tags["phone"].orEmpty(),tags["contact:phone"].orEmpty()).flatMap { it.split(';') }) {
            val n = deepNumberKey(raw.trim(),"US") ?: continue
            val row = "$n\t$name\t${cleanOsm(category)}\t0\t\t0"
            if(seen.add(row)) { require(seen.size <= 400_000) { "Too many directory entries" }; line(row) }
        }
    }
    fun primitive(block: ByteArray) {
        var strings = emptyList<String>(); val groups = mutableListOf<ByteArray>()
        Proto(block).fields { f,w,p -> when(f) {
            1 -> { require(w==2); val table = mutableListOf<String>(); Proto(p.bytes()).fields { sf,sw,sp -> if(sf==1 && sw==2) table.add(text(sp.bytes())) else sp.skip(sw) }; strings=table }
            2 -> { require(w==2); groups.add(p.bytes()) }; else -> p.skip(w)
        } }
        require(strings.isNotEmpty()) { "Missing OSM string table" }
        if(strings.none { it == "phone" || it == "contact:phone" }) return
        fun tags(keys: List<Int>, values: List<Int>) { require(keys.size==values.size); val map=mutableMapOf<String,String>(); for(i in keys.indices) { val k=strings[keys[i]]; if(k in wantedTags) map[k]=strings[values[i]] }; emit(map) }
        for(group in groups) Proto(group).fields { f,w,p ->
            if(w!=2 || f !in 1..4) { p.skip(w) } else {
                val entity=Proto(p.bytes())
                if(f==2) {
                    val kv=mutableListOf<Int>(); entity.fields { ef,ew,ep -> if(ef==10) ep.ints(ew,kv) else ep.skip(ew) }
                    var i=0; val map=mutableMapOf<String,String>()
                    while(i<kv.size) { val key=kv[i++]; if(key==0) { emit(map); map.clear() } else { require(i<kv.size); val value=kv[i++]; val k=strings[key]; if(k in wantedTags) map[k]=strings[value] } }
                    require(map.isEmpty()) { "Unterminated dense OSM tags" }
                } else {
                    val keys=mutableListOf<Int>(); val values=mutableListOf<Int>(); entity.fields { ef,ew,ep -> when(ef) { 2 -> ep.ints(ew,keys); 3 -> ep.ints(ew,values); else -> ep.skip(ew) } }; tags(keys,values)
                }
            }
        }
    }
    val reader = DataInputStream(input.buffered()); var headerSeen=false; var blocks=0
    while(true) {
        onBlock()
        val first=reader.read(); if(first==-1) break
        val size=(first shl 24) or (reader.readUnsignedByte() shl 16) or (reader.readUnsignedByte() shl 8) or reader.readUnsignedByte()
        require(size in 1..65536) { "Invalid OSM block header" }
        val header=ByteArray(size); reader.readFully(header); var type=""; var blobSize=0L
        Proto(header).fields { f,w,p -> when(f) { 1 -> {require(w==2);type=text(p.bytes())}; 3 -> {require(w==0);blobSize=p.varint()}; else -> p.skip(w) } }
        require(blobSize in 1..(32L*1024*1024)) { "OSM block exceeds size limit" }
        val blob=ByteArray(blobSize.toInt()); reader.readFully(blob); var raw:ByteArray?=null; var compressed:ByteArray?=null; var rawSize=0L
        Proto(blob).fields { f,w,p -> when(f) { 1 -> {require(w==2);raw=p.bytes()}; 2 -> {require(w==0);rawSize=p.varint()}; 3 -> {require(w==2);compressed=p.bytes()}; else -> p.skip(w) } }
        val payload=raw ?: run { require(rawSize in 1..(32L*1024*1024) && compressed!=null) { "Unsupported OSM compression" }; val b=ByteArray(rawSize.toInt()); DataInputStream(InflaterInputStream(compressed!!.inputStream())).use { it.readFully(b);require(it.read()==-1) }; b }
        when(type) {
            "OSMHeader" -> { require(!headerSeen); val features=mutableSetOf<String>(); Proto(payload).fields { f,w,p -> if(f==4 && w==2) features.add(text(p.bytes())) else p.skip(w) }; require("OsmSchema-V0.6" in features && features.all { it in setOf("OsmSchema-V0.6","DenseNodes") }) { "Unsupported OSM extract" }; headerSeen=true }
            "OSMData" -> { require(headerSeen); primitive(payload); blocks++ }
            else -> error("Unexpected OSM block")
        }
    }
    require(headerSeen && blocks>0 && seen.isNotEmpty()) { "No public business numbers found in extract" }
    return out.toByteArray()
}
