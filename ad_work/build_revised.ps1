$ErrorActionPreference='Stop'
$ffmpeg='C:\Users\anik_\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg.Essentials_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-8.1.1-essentials_build\bin\ffmpeg.exe'
$r='C:\Users\anik_\Downloads\Screen_recording_20260811_192159.webm'
$d='C:\Users\anik_\Downloads\Screen_recording_20260811_192037.webm'
$a1='C:\Users\anik_\Downloads\ElevenLabs_video_google-veo-3-1-fast_Continue the ex_2026-08-11T08_59_49.mp4'
$a2='C:\Users\anik_\Downloads\ElevenLabs_video_google-veo-3-1-fast_Vertical 9_16, _2026-08-11T08_56_17.mp4'
$logo='C:\Users\anik_\Downloads\rokto\RoktoBondhu-logo.png'
$out='C:\Users\anik_\Downloads\rokto\RoktoBondhu_Facebook_Ad_10s.mp4'
$f=@"
[3:v]trim=1.8:3.35,setpts=PTS-STARTPTS,split=2[b0][f0];[b0]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,gblur=sigma=35,eq=brightness=-.18:saturation=.75[bb0];[f0]scale=1080:980:force_original_aspect_ratio=decrease,eq=contrast=1.06:saturation=1.12[ff0];[bb0][ff0]overlay=(W-w)/2:(H-h)/2,drawbox=0:0:iw:ih:0x22030b@.20:t=fill,fps=30,settb=AVTB[v0];
[0:v]trim=7.6:10.15,setpts=PTS-STARTPTS,scale=1080:2400,crop=1080:1920:0:240,eq=contrast=1.05:saturation=1.06,drawbox=0:1370:iw:550:black@.28:t=fill,fps=30,settb=AVTB[v1];
[1:v]trim=9.0:11.55,setpts=PTS-STARTPTS,scale=1080:2400,crop=1080:1920:0:240,eq=contrast=1.05:saturation=1.08,drawbox=0:1370:iw:550:black@.28:t=fill,fps=30,settb=AVTB[v2];
[2:v]trim=1.75:3.90,setpts=PTS-STARTPTS,split=2[b3][f3];[b3]scale=1080:1920:force_original_aspect_ratio=increase,crop=1080:1920,gblur=sigma=35,eq=brightness=-.16:saturation=.8[bb3];[f3]scale=1080:980:force_original_aspect_ratio=decrease,eq=contrast=1.07:saturation=1.14[ff3];[bb3][ff3]overlay=(W-w)/2:(H-h)/2,drawbox=0:0:iw:ih:0x18040b@.12:t=fill,fps=30,settb=AVTB[v3];
color=c=0x350712:s=1080x1920:d=1.45:r=30,format=rgba,drawbox=120:560:840:810:0x17040a@.75:t=fill,drawbox=120:560:840:6:0xef233c@1:t=fill[card];[4:v]scale=470:470,colorkey=0xEBEBEB:.18:.10[lg];[card][lg]overlay=(W-w)/2:610,fps=30,settb=AVTB,format=yuv420p[v4];
[v0][v1]xfade=fade:.12:1.43[x1];[x1][v2]xfade=fade:.12:3.86[x2];[x2][v3]xfade=fade:.12:6.29[x3];[x3][v4]xfade=fade:.16:8.28,ass='C\:/Users/anik_/Downloads/rokto/ad_work/revised_overlays.ass',tpad=stop_mode=clone:stop_duration=.4[vout];
sine=f=52:d=10:r=48000,volume=.035[bed1];sine=f=104:d=10:r=48000,volume=.014[bed2];sine=f=70:d=.16:r=48000,volume=.7,afade=t=out:st=.04:d=.12,adelay=180[h1];sine=f=64:d=.18:r=48000,volume=.75,afade=t=out:st=.04:d=.14,adelay=720[h2];sine=f=880:d=.18:r=48000,volume=.16,afade=t=out:st=.02:d=.16,adelay=3980[p1];sine=f=1320:d=.26:r=48000,volume=.11,afade=t=out:st=.02:d=.24,adelay=4070[p2];anoisesrc=color=pink:d=.34:r=48000,highpass=f=700,lowpass=f=6500,volume=.05,afade=t=in:d=.08,afade=t=out:st=.12:d=.22,adelay=6250[wh];sine=f=440:d=1.2:r=48000,volume=.035,afade=t=in:d=.25,afade=t=out:st=.65:d=.55,adelay=8300[ch];[bed1][bed2][h1][h2][p1][p2][wh][ch]amix=8:normalize=0,alimiter=.88,apad,atrim=0:10[aout]
"@
& $ffmpeg -y -i $r -i $d -i $a1 -i $a2 -loop 1 -i $logo -filter_complex $f -map '[vout]' -map '[aout]' -t 10 -r 30 -c:v libx264 -preset medium -crf 18 -profile:v high -pix_fmt yuv420p -c:a aac -b:a 192k -ar 48000 -movflags +faststart $out
if($LASTEXITCODE-ne 0){exit $LASTEXITCODE}
