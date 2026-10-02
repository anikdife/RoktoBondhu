$ErrorActionPreference='Stop'
$ff='C:\Users\anik_\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg.Essentials_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-8.1.1-essentials_build\bin\ffmpeg.exe'
$out='C:\Users\anik_\Downloads\rokto\RoktoBondhu_Refined_Story_Ad_55s.mp4'
$f=@"
[0:v]trim=0:8,setpts=PTS-STARTPTS,fps=30[v0];[0:a]atrim=0:8,asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo[a0];
[1:v]trim=0:8,setpts=PTS-STARTPTS,fps=30[v1];[1:a]atrim=0:8,asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo[a1];
[5:v]scale=864:1920,pad=1080:1920:108:0:0xf5f8ef,trim=0:.95,setpts=PTS-STARTPTS,fps=30[v2];anullsrc=r=48000:cl=stereo:d=.95[a2];
[5:v]scale=864:1920,pad=1080:1920:108:0:0xf5f8ef,zoompan=z='1+1.35*on/23':x='max(0,860-iw/zoom/2)':y='max(0,1740-ih/zoom/2)':d=24:s=1080x1920:fps=30,trim=0:.8,setpts=PTS-STARTPTS[v3];sine=f=760:d=.14:r=48000,volume=.15,adelay=580,apad=pad_dur=.8,atrim=0:.8,pan=stereo|c0=c0|c1=c0[a3];
[6:v]scale=864:1920,pad=1080:1920:108:0:0x0d162b,trim=0:1.2,setpts=PTS-STARTPTS,fps=30[v4];anullsrc=r=48000:cl=stereo:d=1.2[a4];
[7:v]scale=864:1920,pad=1080:1920:108:0:0x0d162b,trim=0:1.2,setpts=PTS-STARTPTS,fps=30[v5];anullsrc=r=48000:cl=stereo:d=1.2[a5];
[8:v]scale=864:1920,pad=1080:1920:108:0:0x0d162b,tpad=stop_mode=clone:stop_duration=.15,trim=0:2.8,setpts=PTS-STARTPTS,fps=30[v6];[8:a]aresample=48000,aformat=channel_layouts=stereo,apad=pad_dur=.15,atrim=0:2.8,asetpts=PTS-STARTPTS[a6];
[2:v]trim=0:8,setpts=PTS-STARTPTS,fps=30[v7];[2:a]atrim=0:8,asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo[a7];
[9:v]trim=.8:2.4,setpts=PTS-STARTPTS,scale=864:1920,pad=1080:1920:108:0:0x0d162b,fps=30[v8];[9:a]atrim=.8:2.4,asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo[a8];
[9:v]trim=8.7:11.1,setpts=PTS-STARTPTS,scale=864:1920,pad=1080:1920:108:0:0x0d162b,fps=30[v9];[9:a]atrim=8.7:11.1,asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo[a9];
[3:v]trim=0:8,setpts=PTS-STARTPTS,fps=30[v10];[3:a]atrim=0:8,asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo[a10];
[4:v]trim=0:8,setpts=PTS-STARTPTS,fps=30[v11];[4:a]atrim=0:8,asetpts=PTS-STARTPTS,aresample=48000,aformat=channel_layouts=stereo[a11];
color=0xf7f8f2:s=1080x1920:d=4:r=30[eb];[10:v]scale=620:620,colorkey=0xebebeb:.18:.1[lg];[eb][lg]overlay=(W-w)/2:340,format=yuv420p[v12];anullsrc=r=48000:cl=stereo:d=4[a12];
[v0][a0][v1][a1][v2][a2][v3][a3][v4][a4][v5][a5][v6][a6][v7][a7][v8][a8][v9][a9][v10][a10][v11][a11][v12][a12]concat=n=13:v=1:a=1[vc][ac];[vc]ass='C\:/Users/anik_/Downloads/rokto/final_ad_work/refined_copy.ass'[vo];
sine=f=50:d=55:r=48000,volume=.009,afade=t=in:d=2,afade=t=out:st=51:d=4[m1];sine=f=100:d=55:r=48000,volume=.0035,afade=t=in:d=7,afade=t=out:st=51:d=4[m2];anoisesrc=color=pink:d=.35:r=48000,highpass=f=750,lowpass=f=6500,volume=.05,afade=t=out:st=.1:d=.25,adelay=15900,pan=stereo|c0=c0|c1=c0[w1];anoisesrc=color=pink:d=.45:r=48000,highpass=f=750,lowpass=f=6500,volume=.055,afade=t=out:st=.12:d=.33,adelay=19950,pan=stereo|c0=c0|c1=c0[w2];sine=f=980:d=.18:r=48000,volume=.12,adelay=22700,pan=stereo|c0=c0|c1=c0[n1];sine=f=1480:d=.24:r=48000,volume=.08,adelay=22810,pan=stereo|c0=c0|c1=c0[n2];sine=f=440:d=3:r=48000,volume=.025,afade=t=in:d=.45,afade=t=out:st=1.5:d=1.5,adelay=51000,pan=stereo|c0=c0|c1=c0[ch];[ac][m1][m2][w1][w2][n1][n2][ch]amix=8:normalize=0,alimiter=.92,atrim=0:55[ao]
"@
& $ff -y -i 'C:\Users\anik_\Downloads\clip 1 for roktobondhu.mp4' -i 'C:\Users\anik_\Downloads\clip 2.2 for roktobondhu.mp4' -i 'C:\Users\anik_\Downloads\clip 3 for roktobondhu.mp4' -i 'C:\Users\anik_\Downloads\clip 4 for roktobondhu.mp4' -i 'C:\Users\anik_\Downloads\clip 5 for roktobondhu.mp4' -loop 1 -t 3 -i 'C:\Users\anik_\Downloads\home.png' -loop 1 -t 3 -i 'C:\Users\anik_\Downloads\blood request.png' -loop 1 -t 3 -i 'C:\Users\anik_\Downloads\blood request map selection.png' -i 'C:\Users\anik_\Downloads\broadcasting.webm' -i 'C:\Users\anik_\Downloads\request received.webm' -loop 1 -t 4 -i 'C:\Users\anik_\Downloads\rokto\RoktoBondhu-logo.png' -filter_complex $f -map '[vo]' -map '[ao]' -t 55 -r 30 -c:v libx264 -preset medium -crf 20 -pix_fmt yuv420p -c:a aac -b:a 192k -movflags +faststart $out
if($LASTEXITCODE-ne 0){exit $LASTEXITCODE}
