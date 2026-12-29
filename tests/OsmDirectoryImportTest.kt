import com.pgdevhouse.callerlens.data.osmDirectoryPack
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.DeflaterOutputStream
private fun v(n:Int):ByteArray { var x=n; val b=ByteArrayOutputStream();while(x>=128){b.write((x and 127) or 128);x=x ushr 7};b.write(x);return b.toByteArray() }
private fun f(n:Int,b:ByteArray)=v(n*8+2)+v(b.size)+b
private fun s(n:Int,t:String)=f(n,t.toByteArray())
private fun i(n:Int,x:Int)=v(n*8)+v(x)
private fun list(vararg ns:Int)=ns.fold(byteArrayOf()){a,b->a+v(b)}
private fun block(t:String,p:ByteArray,z:Boolean=false):ByteArray { val blob=if(z){ val a=ByteArrayOutputStream(); DeflaterOutputStream(a).use{it.write(p)};i(2,p.size)+f(3,a.toByteArray()) }else f(1,p);val header=s(1,t)+i(3,blob.size);val out=ByteArrayOutputStream();DataOutputStream(out).use{it.writeInt(header.size);it.write(header);it.write(blob)};return out.toByteArray() }
fun main(){
    val header=block("OSMHeader",s(4,"OsmSchema-V0.6")+s(4,"DenseNodes"))
    val table=listOf("","name","Test Clinic","amenity","clinic","phone","4105550142","access","private","Another Shop","shop","books","4105550143").fold(byteArrayOf()){a,b->a+s(1,b)}
    val dense=f(10,list(1,2,3,4,5,6,0,1,9,10,11,5,12,7,8,0))
    val way=f(2,list(1,10,5))+f(3,list(9,11,12))
    val duplicate=f(2,list(1,3,5))+f(3,list(2,4,6))
    val data=block("OSMData",f(1,table)+f(2,f(2,dense)+f(3,way)+f(1,duplicate)),true)
    val result=osmDirectoryPack((header+data).inputStream(),"Test region",10).toString(Charsets.UTF_8)
    check(result.startsWith("CALLERLENS-PACK-1\tOSM\tTest region\n"))
    check(result.contains("+14105550142\tTest Clinic\tamenity: clinic\t0\t\t0"))
    check(result.contains("+14105550143\tAnother Shop\tshop: books\t0\t\t0"))
    check(result.trimEnd().lines().size==3)
    check(runCatching{osmDirectoryPack((header+data.copyOf(data.size-1)).inputStream(),"Test",10)}.isFailure)
    check(runCatching{osmDirectoryPack(data.inputStream(),"Test",10)}.isFailure)
    println("6 OSM PBF import checks passed (synthetic extract, number-normalization test double)")
}
