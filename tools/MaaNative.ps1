# Shared by App, Beta and Local.
function Expand-MaaRuntime([string]$Archive,[string]$Temp,[string]$Abi) {
    $expected='4135762EC087F90E672A1A22A063C9C9BF5D487B85183975D7D805B36BB3A86F'
    if((Get-FileHash -LiteralPath $Archive).Hash -ne $expected){throw 'MaaFramework archive mismatch'}
    $zip=[IO.Compression.ZipFile]::OpenRead($Archive)
    try{
        foreach($item in $zip.Entries){
            if($item.FullName -cmatch '^include/MaaFramework/(?:[A-Za-z]+/)?[A-Za-z0-9]+\.h$'){
                $path=Join-Path $Temp $item.FullName
                [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($path))
                [IO.Compression.ZipFileExtensions]::ExtractToFile($item,$path)
            }
        }
        foreach($part in 'MaaFramework','MaaControlUnit','MaaCustomControlUnit','MaaUtils','opencv_world4','fastdeploy_ppocr','ncnn','onnxruntime','c++_shared'){
            $file="lib$part.so"
            [IO.Compression.ZipFileExtensions]::ExtractToFile($zip.GetEntry("bin/$file"),"$Temp/lib/$Abi/$file")
            $file
        }
    }finally{$zip.Dispose()}
}
function New-MaaBridge([string]$Compiler,[string]$Temp,[string]$Abi,[string]$Application) {
    $bridge=[IO.File]::ReadAllText("$PSScriptRoot/../native/bridge.c")
    $bridge=$bridge.Replace('Java_local_delta_collector_MaaReader_',('Java_'+$Application.Replace('.','_')+'_MaaReader_'))
    [IO.File]::WriteAllText("$Temp/bridge.c",$bridge,[Text.UTF8Encoding]::new($false))
    $ocr=[IO.File]::ReadAllText("$PSScriptRoot/../native/legacy_ocr.c")
    $ocr=$ocr.Replace('Java_local_delta_collector_LegacyOcr_',('Java_'+$Application.Replace('.','_')+'_LegacyOcr_'))
    [IO.File]::WriteAllText("$Temp/legacy_ocr.c",$ocr,[Text.UTF8Encoding]::new($false))
    Run $Compiler @('--target=aarch64-linux-android30','-std=c11','-O2','-Wall','-Wextra','-Werror','-fPIC','-shared',
       '-fstack-protector-strong','-D_FORTIFY_SOURCE=2','-Wl,-z,relro,-z,now,-z,max-page-size=16384',
       '-Wl,--no-undefined','-Wl,--build-id=sha1','-s',"-I$Temp/include","-L$Temp/lib/$Abi","$Temp/bridge.c","$Temp/legacy_ocr.c",'-lMaaFramework','-ldl','-o',"$Temp/lib/$Abi/libstation.so")
}
