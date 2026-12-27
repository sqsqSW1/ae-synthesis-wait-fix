"""Build from an existing GTL installation. No remapped Minecraft method references."""
import argparse, pathlib, subprocess, zipfile, os, shutil, json, hashlib
from pathlib import Path
ROOT=Path(__file__).resolve().parent
os.chdir(ROOT)
ap=argparse.ArgumentParser()
ap.add_argument("instance",type=Path)
ap.add_argument("--jdk",type=Path,default=Path('C:/Program Files/Java/jdk-17'))
ap.add_argument("--libraries", type=Path, help="Override the launcher libraries directory")
ap.add_argument("--test",action='store_true')
args=ap.parse_args()
p=args.instance.resolve()
jdk=args.jdk/'bin'
out=ROOT/'build'
out.mkdir(exist_ok=True)
libs=list((args.libraries or p.parent.parent/'libraries').rglob('*.jar'))
def pick(name, files=libs):
    return next(x for x in files if x.name==name)
mods=list((p/'mods').glob('*.jar'))
gtl=pick('gtlcore-1.2.3.4.jar',mods)
ae=pick('appliedenergistics2-forge-15.4.10.jar',mods)
cgse=out/'cgse-engine-0.5.0.jar'
with zipfile.ZipFile(gtl) as z:
    cgse.write_bytes(z.read('META-INF/jars/'+cgse.name))
forge='-1.20.1-47.4.16.jar'
cp=[pick(x) for x in ('javafmllanguage'+forge,'fmlloader'+forge,'fmlcore'+forge,'mixin-0.8.5.jar',
    'guava-31.1-jre.jar','gson-2.10.1.jar','log4j-api-2.19.0.jar','log4j-core-2.19.0.jar',
    'asm-9.8.jar','asm-tree-9.8.jar','asm-util-9.8.jar','asm-analysis-9.8.jar','asm-commons-9.8.jar')]
cp += [cgse,gtl,ae]
def path(paths):return os.pathsep.join(map(str,paths))
def compile_to(src,dest,extra=[]):
    if dest.exists():
        assert dest.parent==out and dest.name in ['classes','testclasses','transformed']
        shutil.rmtree(dest)
    dest.mkdir()
    subprocess.run([jdk/'javac','-encoding','UTF-8','--release','17','-proc:none','-cp',path(extra+cp),
                    '-d',dest,*sorted(Path(src).rglob('*.java'))],check=True)
classes=out/'classes'
compile_to('src',classes)
dist=ROOT/'dist'
dist.mkdir(exist_ok=True)
artifact=dist/'AE-Window-Fix-0.7.0-experimental-GTL1.4.5.5.jar'
with zipfile.ZipFile(artifact,'w',zipfile.ZIP_DEFLATED) as jar:
    def add(name,data):
        entry=zipfile.ZipInfo(name,(2026,1,1,0,0,0))
        jar.writestr(entry,data,compress_type=zipfile.ZIP_DEFLATED)
    add('META-INF/MANIFEST.MF',b'Manifest-Version: 1.0\r\nFMLModType: MOD\r\nAutomatic-Module-Name: local.aeopen\r\nMixinConfigs: aewindowfix.mixins.json\r\n\r\n')
    for base in [ROOT/'resources',classes]:
        for f in sorted(base.rglob('*')):
            if f.is_file():add(f.relative_to(base).as_posix(),f.read_bytes())
with zipfile.ZipFile(artifact) as jar:
    assert jar.testzip()==None
    for c in json.loads(jar.read('aewindowfix.mixins.json'))['mixins']:
        assert jar.read('local/aeopen/mixin/'+c+'.class')[7]==61
print(artifact,hashlib.sha256(artifact.read_bytes()).hexdigest(),flush=True)
if args.test:
    tests=out/'testclasses'
    compile_to('test',tests,[artifact])
    shutil.copytree('testservices',tests,dirs_exist_ok=True)
    trans=out/'transformed'
    if trans.exists():shutil.rmtree(trans)
    trans.mkdir()
    def run(main,extra=[],args2=[]):
        subprocess.run([jdk/'java','-Dfile.encoding=UTF-8','-Xverify:all','-cp',path(extra+[tests,artifact]+cp),main,*args2],check=True)
    previous=Path('../ae-window-fix-0.6/dist/AE-Window-Fix-0.6.0-experimental-GTL1.4.5.5.jar')
    if previous.exists():
        run('verify.Weave',[previous])
        run('verify.Priority',[trans,previous],['v06'])
        run('verify.Burst',[trans,previous],['v06'])
        run('verify.Cost',[trans,previous],['v06'])
        for case in ('LongBranch','Stall','Streaming','Deep','Fanout','Region'):
            run('verify.'+case,[trans,previous],['v06'])
    run('verify.Weave')
    run('verify.Priority',[trans],['v07'])
    run('verify.Burst',[trans],['v07'])
    run('verify.Cost',[trans],['v07'])
    run('verify.Streaming',[trans],['v07'])
    run('verify.LongBranch',[trans],['v07'])
    run('verify.Stall',[trans],['v07'])
    run('verify.Region',[trans],['v07'])
    run('verify.Deep',[trans],['v07'])
    run('verify.Fanout',[trans],['v07'])
    run('verify.Scenario',args2=['baseline'])
    run('verify.Scenario',[trans],['observed'])
    diag=Path('../ae-dispatch-diagnostics/dist/AE-Dispatch-Diagnostics-0.1.0-GTL1.4.5.5.jar')
    if diag.exists():
        print('With diagnostics',flush=True)
        run('verify.Weave',[diag],['both'])
        run('verify.Scenario',[trans,diag],['observed'])
        run('verify.Priority',[trans,diag],['v07'])
        run('verify.Deep',[trans,diag],['v07'])
        run('verify.Fanout',[trans,diag],['v07'])
        run('verify.Streaming',[trans,diag],['v07'])
        run('verify.LongBranch',[trans,diag],['v07'])
        run('verify.Stall',[trans,diag],['v07'])
        run('verify.Region',[trans,diag],['v07'])
    print('PASS')
