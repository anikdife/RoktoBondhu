$ErrorActionPreference = 'Stop'
$ffmpeg = 'C:\Users\anik_\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg.Essentials_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-8.1.1-essentials_build\bin\ffmpeg.exe'
$receiver = 'C:\Users\anik_\Downloads\Screen_recording_20260811_192159.webm'
$donor = 'C:\Users\anik_\Downloads\Screen_recording_20260811_192037.webm'
$ai1 = 'C:\Users\anik_\Downloads\ElevenLabs_video_google-veo-3-1-fast_Continue the ex_2026-08-11T08_59_49.mp4'
$ai2 = 'C:\Users\anik_\Downloads\ElevenLabs_video_google-veo-3-1-fast_Vertical 9_16, _2026-08-11T08_56_17.mp4'
$ass = 'C\:/Users/anik_/Downloads/rokto/ad_work/overlays.ass'
$out = 'C:\Users\anik_\Downloads\rokto\ROKTO_Facebook_Ad_10s.mp4'

$filter = @"
[3:v]trim=start=0:end=1.55,setpts=PTS-STARTPTS,split=2[a0bg][a0fg];
[a0bg]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,gblur=sigma=35,eq=brightness=-0.18:saturation=0.75[a0b];
[a0fg]scale=1080:980:force_original_aspect_ratio=decrease,eq=contrast=1.06:saturation=1.12[a0f];
[a0b][a0f]overlay=(W-w)/2:(H-h)/2,drawbox=x=0:y=0:w=iw:h=ih:color=0x22030b@0.20:t=fill[v0];
[0:v]trim=start=0.4:end=2.95,setpts=PTS-STARTPTS,scale=1080:2400,crop=1080:1920:0:240,eq=contrast=1.05:saturation=1.06,drawbox=x=0:y=1370:w=iw:h=550:color=black@0.28:t=fill[v1];
[1:v]trim=start=0.5:end=3.05,setpts=PTS-STARTPTS,scale=1080:2400,crop=1080:1920:0:240,eq=contrast=1.05:saturation=1.08,drawbox=x=0:y=1370:w=iw:h=550:color=black@0.28:t=fill[v2];
[2:v]trim=start=0.3:end=2.45,setpts=PTS-STARTPTS,split=2[a3bg][a3fg];
[a3bg]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,gblur=sigma=35,eq=brightness=-0.16:saturation=0.8[a3b];
[a3fg]scale=1080:980:force_original_aspect_ratio=decrease,eq=contrast=1.07:saturation=1.14[a3f];
[a3b][a3f]overlay=(W-w)/2:(H-h)/2,drawbox=x=0:y=0:w=iw:h=ih:color=0x18040b@0.12:t=fill[v3];
color=c=0x350712:s=1080x1920:d=1.45:r=30,format=yuv420p,drawbox=x=150:y=695:w=780:h=500:color=0x17040a@0.75:t=fill,drawbox=x=150:y=695:w=780:h=6:color=0xef233c@1:t=fill[v4];
[v0][v1]xfade=transition=fade:duration=0.12:offset=1.43[x1];
[x1][v2]xfade=transition=fade:duration=0.12:offset=3.86[x2];
[x2][v3]xfade=transition=fade:duration=0.12:offset=6.29[x3];
[x3][v4]xfade=transition=fade:duration=0.16:offset=8.28,ass='$ass'[vout];
sine=f=52:d=10:r=48000,volume=0.035,afade=t=in:d=0.4,afade=t=out:st=9.4:d=0.6[bed1];
sine=f=104:d=10:r=48000,volume=0.014,afade=t=in:d=1.0,afade=t=out:st=9.3:d=0.7[bed2];
sine=f=70:d=0.16:r=48000,volume=0.7,afade=t=out:st=0.04:d=0.12,adelay=180|180[h1];
sine=f=64:d=0.18:r=48000,volume=0.75,afade=t=out:st=0.04:d=0.14,adelay=720|720[h2];
sine=f=880:d=0.18:r=48000,volume=0.16,afade=t=out:st=0.02:d=0.16,adelay=3980|3980[p1];
sine=f=1320:d=0.26:r=48000,volume=0.11,afade=t=out:st=0.02:d=0.24,adelay=4070|4070[p2];
anoisesrc=color=pink:d=0.34:r=48000,highpass=f=700,lowpass=f=6500,volume=0.05,afade=t=in:d=0.08,afade=t=out:st=0.12:d=0.22,adelay=6250|6250[whoosh];
sine=f=440:d=1.2:r=48000,volume=0.035,afade=t=in:d=0.25,afade=t=out:st=0.65:d=0.55,adelay=8300|8300[chime];
[bed1][bed2][h1][h2][p1][p2][whoosh][chime]amix=inputs=8:normalize=0,alimiter=limit=0.88,atrim=0:10[aout]
"@

& $ffmpeg -y -i $receiver -i $donor -i $ai1 -i $ai2 -filter_complex $filter -map '[vout]' -map '[aout]' -t 10 -r 30 -c:v libx264 -preset medium -crf 18 -profile:v high -pix_fmt yuv420p -c:a aac -b:a 192k -ar 48000 -movflags +faststart $out
Write-Output $out
