$ErrorActionPreference='Stop'
$ff='C:\Users\anik_\AppData\Local\Microsoft\WinGet\Packages\Gyan.FFmpeg.Essentials_Microsoft.Winget.Source_8wekyb3d8bbwe\ffmpeg-8.1.1-essentials_build\bin\ffmpeg.exe'
$out='C:\Users\anik_\Downloads\rokto\RoktoBondhu_Story_Ad_35s.mp4'
$f=@"
[0:v]scale=1200:2133,crop=1080:1920,zoompan=z='min(zoom+0.0007,1.08)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=114:s=1080x1920:fps=30,trim=0:3.8,setpts=PTS-STARTPTS[v0];
[0:v]scale=1200:2133,crop=1080:1920,zoompan=z='1.08':x='iw/2-(iw/zoom/2)-40':y='ih/2-(ih/zoom/2)':d=78:s=1080x1920:fps=30,drawbox=0:0:iw:ih:0x113319@0.12:t=fill,trim=0:2.6,setpts=PTS-STARTPTS[v1];
[2:v]scale=1080:2400,crop=1080:1920:0:160,zoompan=z='if(lte(on,25),1,1+0.007*(on-25))':x='if(lte(on,25),0,515)':y='if(lte(on,25),0,520)':d=60:s=1080x1920:fps=30,trim=0:2,setpts=PTS-STARTPTS[v2];
[3:v]scale=1080:2400,crop=1080:1920:0:120,fps=30,trim=0:2.8,setpts=PTS-STARTPTS[v3];
[4:v]scale=1080:2400,crop=1080:1920:0:120,fps=30,trim=0:2.9,setpts=PTS-STARTPTS[v4];
[5:v]scale=1080:2400,crop=1080:1920:0:180,fps=30,trim=0:2.6,setpts=PTS-STARTPTS[v5];
[1:v]scale=1200:2133,crop=1080:1920,zoompan=z='min(zoom+0.0008,1.07)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d=105:s=1080x1920:fps=30,trim=0:3.5,setpts=PTS-STARTPTS[v6];
[6:v]trim=2.8:5.7,setpts=PTS-STARTPTS,scale=1080:2400,crop=1080:1920:0:200,fps=30[v7];
[0:v]scale=540:960:force_original_aspect_ratio=increase,crop=540:960[ga];[1:v]scale=540:960:force_original_aspect_ratio=increase,crop=540:960[do];[ga][do]hstack,split=2[sp1][sp2];[sp1]pad=1080:1920:0:480:0x0d1428,drawbox=538:480:4:960:0xef3340:t=fill,fps=30,trim=0:3.1,setpts=PTS-STARTPTS[v8];[sp2]pad=1080:1920:0:480:0x0d1428,drawbox=538:480:4:960:0x21b573:t=fill,fps=30,trim=0:4.0,setpts=PTS-STARTPTS[v9];
color=0x330712:s=1080x1920:d=4.8:r=30[bg];[7:v]scale=650:650,colorkey=0xebebeb:0.18:0.1[lg];[bg][lg]overlay=(W-w)/2:360,fps=30,format=yuv420p[v10];
[v0][v1][v2][v3][v4][v5][v6][v7][v8][v9][v10]concat=n=11:v=1:a=0,ass='C\:/Users/anik_/Downloads/rokto/ad_v2_assets/copy.ass'[vo];
sine=f=55:d=35:r=48000,volume=0.025[bed];anoisesrc=color=pink:d=0.4:r=48000,highpass=f=700,volume=0.035,adelay=6200[w1];sine=f=1040:d=0.22:r=48000,volume=0.14,afade=t=out:st=0.03:d=0.19,adelay=16900[n1];sine=f=1560:d=0.28:r=48000,volume=0.10,afade=t=out:st=0.04:d=0.24,adelay=17020[n2];sine=f=440:d=2:r=48000,volume=0.025,afade=t=in:d=0.5,afade=t=out:st=1:d=1,adelay=30000[ch];[bed][w1][n1][n2][ch]amix=5:normalize=0,alimiter=0.9,atrim=0:35[a]
"@
& $ff -y -loop 1 -t 10 -i 'C:\Users\anik_\Downloads\rokto\ad_v2_assets\guardian.png' -loop 1 -t 10 -i 'C:\Users\anik_\Downloads\rokto\ad_v2_assets\donor.png' -loop 1 -t 5 -i 'C:\Users\anik_\Downloads\home.png' -loop 1 -t 5 -i 'C:\Users\anik_\Downloads\blood request.png' -loop 1 -t 5 -i 'C:\Users\anik_\Downloads\blood request map selection.png' -i 'C:\Users\anik_\Downloads\broadcasting.webm' -i 'C:\Users\anik_\Downloads\request received.webm' -loop 1 -t 5 -i 'C:\Users\anik_\Downloads\rokto\RoktoBondhu-logo.png' -filter_complex $f -map '[vo]' -map '[a]' -t 35 -r 30 -c:v libx264 -preset medium -crf 18 -pix_fmt yuv420p -c:a aac -b:a 192k -movflags +faststart $out
if($LASTEXITCODE-ne 0){exit $LASTEXITCODE}
