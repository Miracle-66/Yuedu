param([string]$Path,[int]$Ox=12,[int]$Oy=52)
Add-Type -AssemblyName System.Drawing
$bmp=New-Object System.Drawing.Bitmap $Path
$W=$bmp.Width;$H=$bmp.Height
$rows=@{}
for($y=0;$y -lt $H;$y++){
  for($x=0;$x -lt $W;$x++){
    $c=$bmp.GetPixel($x,$y)
    if($c.R -ge 75 -and $c.R -le 145 -and $c.G -ge 50 -and $c.G -le 115 -and $c.B -ge 135 -and $c.B -le 205){
      if(-not $rows.ContainsKey($y)){$rows[$y]=New-Object System.Collections.ArrayList}
      [void]$rows[$y].Add($x)
    }
  }
}
Write-Output ("image {0}x{1} purpleRows={2}" -f $W,$H,$rows.Count)
$ys=@($rows.Keys | Sort-Object)
if($ys.Count -eq 0){ $bmp.Dispose(); return }
$bands=@(); $s=$ys[0];$p=$ys[0]
foreach($y in $ys[1..($ys.Count-1)]){ if($y -le $p+15){$p=$y}else{ $bands+=,@($s,$p); $s=$y;$p=$y } }
$bands+=,@($s,$p)
foreach($b in $bands){
  if($b[0] -lt 30){ continue }
  $xs=New-Object System.Collections.ArrayList
  for($y=$b[0];$y -le $b[1];$y++){ if($rows.ContainsKey($y)){ foreach($x in $rows[$y]){ [void]$xs.Add($x) } } }
  $sx=@($xs | Sort-Object -Unique)
  $cs=$sx[0];$cp=$sx[0]
  $emit={ param($a,$bb,$y0,$y1) Write-Output ("  band clientY {0}..{1} clientX {2}..{3} center ({4},{5}) w={6} h={7}" -f ($y0-$Oy),($y1-$Oy),($a-$Ox),($bb-$Ox),[int]((($a+$bb)/2)-$Ox),[int]((($y0+$y1)/2)-$Oy),($bb-$a+1),($y1-$y0+1)) }
  foreach($x in $sx[1..($sx.Count-1)]){ if($x -le $cp+25){$cp=$x}else{ & $emit $cs $cp $b[0] $b[1]; $cs=$x;$cp=$x } }
  & $emit $cs $cp $b[0] $b[1]
}
$bmp.Dispose()
