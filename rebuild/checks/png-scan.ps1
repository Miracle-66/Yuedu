param([string]$Path,[int]$Ox=7,[int]$Oy=30)
Add-Type -AssemblyName System.Drawing
$bmp=New-Object System.Drawing.Bitmap $Path
$w=$bmp.Width; $h=$bmp.Height
$purple=@{}
$gray=@{}
for($y=0;$y -lt $h;$y++){
  $minx=-1;$maxx=-1;$cnt=0;$gminx=-1;$gmaxx=-1;$gcnt=0
  for($x=0;$x -lt $w;$x++){
    $c=$bmp.GetPixel($x,$y)
    if($c.R -ge 80 -and $c.R -le 140 -and $c.G -ge 55 -and $c.G -le 110 -and $c.B -ge 140 -and $c.B -le 200){ $cnt++; if($minx -lt 0){$minx=$x};$maxx=$x }
    elseif([Math]::Abs($c.R-121) -le 14 -and [Math]::Abs($c.G-116) -le 14 -and [Math]::Abs($c.B-126) -le 14){ $gcnt++; if($gminx -lt 0){$gminx=$x};$gmaxx=$x }
  }
  if($cnt -ge 3){ $purple[$y]="purple n=$cnt x=$minx..$maxx" }
  if($gcnt -ge 150){ $gray[$y]="grayline n=$gcnt x=$gminx..$gmaxx" }
}
Write-Output "size $w x $h"
Write-Output "== purple rows (client y = row - $Oy) =="
$run=@()
foreach($y in ($purple.Keys | Sort-Object)){ $run+=$y }
# compress ranges
if($run.Count -gt 0){
  $s=$run[0];$p=$run[0]
  foreach($y in $run[1..($run.Count-1)]){
    if($y -le $p+2){$p=$y}else{ Write-Output ("rows {0}..{1} (client {2}..{3}) : {4}" -f $s,$p,($s-$Oy),($p-$Oy),$purple[$s]); $s=$y;$p=$y }
  }
  Write-Output ("rows {0}..{1} (client {2}..{3}) : {4}" -f $s,$p,($s-$Oy),($p-$Oy),$purple[$s])
}
Write-Output "== gray horizontal lines (client y) =="
$g=@(); foreach($y in ($gray.Keys | Sort-Object)){ $g+=$y }
if($g.Count -gt 0){ $s=$g[0];$p=$g[0]
  foreach($y in $g[1..($g.Count-1)]){
    if($y -le $p+1){$p=$y}else{ Write-Output ("rows {0}..{1} (client {2}..{3}) : {4}" -f $s,$p,($s-$Oy),($p-$Oy),$gray[$s]); $s=$y;$p=$y }
  }
  Write-Output ("rows {0}..{1} (client {2}..{3}) : {4}" -f $s,$p,($s-$Oy),($p-$Oy),$gray[$s])
}
$bmp.Dispose()
