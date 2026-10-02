$ErrorActionPreference='Stop'
$ff='C:\Users\anik_\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg.Essentials_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-8.1.1-essentials_build\bin\ffmpeg.exe'
$out='C:\Users\anik_\Downloads\rokto\RoktoBondhu_Facebook_22s_WifeDonor_V3_AllScenes.mp4'
$f=@"
[0:v]trim=0:3,setpts=PTS-STARTPTS,fps=30[v0];
[1:v]trim=2:5,setpts=PTS-STARTPTS,fps=30[v1];
[5:v]scale=864:1920,pad=1080:1920:108:0:0xf5f8ef,zoompan=z='1+1.3*on/44':x='max(0,860-iw/zoom/2)':y='max(0,1740-ih/zoom/2)':d=45:s=1080x1920:fps=30,trim=0:1.5,setpts=PTS-STARTPTS[v2];
[6:v]scale=864:1920,pad=1080:1920:108:0:0x0d162b,trim=0:2,setpts=PTS-STARTPTS,fps=30[v3];
[2:v]trim=0.5:4.0,setpts=PTS-STARTPTS,fps=30[v4];
[7:v]trim=8.9:10.9,setpts=PTS-STARTPTS,scale=864:1920,pad=1080:1920:108:0:0x0d162b,fps=30[v5];
[3:v]trim=3:6,setpts=PTS-STARTPTS,crop=540:1920:0:0,scale=540:1920,fps=30[left];
[2:v]trim=4.0:7.0,setpts=PTS-STARTPTS,crop=540:1920:270:0,scale=540:1920,fps=30[right];
[left][right]hstack=inputs=2,drawbox=x=536:y=0:w=8:h=1920:color=0xef3340@0.88:t=fill,drawbox=x=542:y=0:w=4:h=1920:color=0x21b573@0.88:t=fill[v6];
color=0xf7f8f2:s=1080x1920:d=4:r=30[bg];[8:v]scale=620:620,colorkey=0xebebeb:0.18:0.1[lg];[bg][lg]overlay=(W-w)/2:340[v7];
[v0][v1][v2][v3][v4][v5][v6][v7]concat=n=8:v=1:a=0,ass='C\:/Users/anik_/Downloads/rokto/final_ad_work/short_copy.ass'[vo];
sine=f=52:d=22:r=48000,volume=0.018,afade=t=in:d=0.5,afade=t=out:st=19:d=3[m1];sine=f=104:d=22:r=48000,volume=0.006,afade=t=in:d=3,afade=t=out:st=19:d=3[m2];anoisesrc=color=pink:d=0.4:r=48000,highpass=f=800,volume=0.035,adelay=5900,pan=stereo|c0=c0|c1=c0[w];sine=f=980:d=0.18:r=48000,volume=0.12,adelay=9400,pan=stereo|c0=c0|c1=c0[n1];sine=f=1480:d=0.26:r=48000,volume=0.08,adelay=9500,pan=stereo|c0=c0|c1=c0[n2];sine=f=440:d=3:r=48000,volume=0.035,afade=t=in:d=0.4,afade=t=out:st=1.5:d=1.5,adelay=18000,pan=stereo|c0=c0|c1=c0[ch];[m1][m2][w][n1][n2][ch]amix=6:normalize=0,alimiter=0.9[bed]
"@
& $ff -y -i 'C:\Users\anik_\Downloads\clip 1 for roktobondhu.mp4' -i 'C:\Users\anik_\Downloads\clip 2.2 for roktobondhu.mp4' -i 'C:\Users\anik_\Downloads\ElevenLabs_video_google-veo-3-1-fast_Create one cont_2026-08-13T01_26_17.mp4' -i 'C:\Users\anik_\Downloads\clip 4 for roktobondhu.mp4' -i 'C:\Users\anik_\Downloads\clip 5 for roktobondhu.mp4' -loop 1 -t 2 -i 'C:\Users\anik_\Downloads\home.png' -i 'C:\Users\anik_\Downloads\broadcasting.webm' -i 'C:\Users\anik_\Downloads\request received.webm' -loop 1 -t 4 -i 'C:\Users\anik_\Downloads\rokto\RoktoBondhu-logo.png' -filter_complex $f -map '[vo]' -map '[bed]' -t 22 -r 30 -c:v libx264 -preset medium -crf 20 -pix_fmt yuv420p -c:a aac -b:a 192k -movflags +faststart 'C:\Users\anik_\Downloads\rokto\wife_donor_v2\wife_v3_bed.mp4'
if($LASTEXITCODE-ne 0){exit $LASTEXITCODE}
& $ff -y -i 'C:\Users\anik_\Downloads\rokto\wife_donor_v2\wife_v3_bed.mp4' -i 'C:\Users\anik_\Downloads\audio 1 for 22secfbad.mp3' -filter_complex "[0:a]volume=0.16[bed2];[1:a]aresample=48000,aformat=channel_layouts=stereo,highpass=f=70,lowpass=f=14000,acompressor=threshold=-20dB:ratio=2:attack=10:release=120:makeup=1.5,volume=1.15,apad,atrim=0:22[voice];[bed2][voice]amix=2:normalize=0,alimiter=0.95,afade=t=out:st=21.65:d=0.35[a]" -map 0:v -map '[a]' -t 22 -c:v copy -c:a aac -b:a 192k -ar 48000 -movflags +faststart $out
if($LASTEXITCODE-ne 0){exit $LASTEXITCODE}
