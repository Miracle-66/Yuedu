param([string]$Path,[string]$Points="0,0")
Add-Type -AssemblyName System.Drawing
$bmp=New-Object System.Drawing.Bitmap $Path
foreach($pt in $Points.Split(';')){
  $xy=$pt.Split(','); $x=[int]$xy[0]; $y=[int]$xy[1]
  if($x -ge $bmp.Width -or $y -ge $bmp.Height){ Write-Output "$pt OUT_OF_RANGE"; continue }
  $c=$bmp.GetPixel($x,$y)
  Write-Output ("{0} = #{1:X2}{2:X2}{3:X2} rgb({4},{5},{6})" -f $pt,$c.R,$c.G,$c.B,$c.R,$c.G,$c.B)
}
Write-Output "size $($bmp.Width) x $($bmp.Height)"
$bmp.Dispose()
