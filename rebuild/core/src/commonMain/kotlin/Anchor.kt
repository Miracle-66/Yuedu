package yuedu

// Only exact, unique local matches become candidates. Never send excerpts to the service.
data class Anchor(val before:String,val after:String) {
    fun candidate(newText:String):Int? {
        val sample=before+after
        if(sample.length<12) return null
        val at=newText.indexOf(sample)
        return if(at<0 || newText.indexOf(sample,at+1)>=0) null else at+before.length
    }
    companion object {
        fun capture(text:String,pos:Int):Anchor {
            require(pos in 0..text.length)
            return Anchor(text.substring(maxOf(0,pos-24),pos),text.substring(pos,minOf(pos+24,text.length)))
        }
    }
}
