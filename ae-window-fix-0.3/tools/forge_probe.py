"""Windows pre-main Forge integration check. Every launch uses a fresh disposable game directory."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
TEST = ROOT / "src/forgeTest"
BUILD = ROOT / "build"
FORGE = "1.20.1-47.4.16"
MC_SHA1 = "0c3ec587af28e5a785c0b4a7b8a30f9a8f78f838"
MOD = ROOT / "dist/AE-Window-Fix-0.3.0-experimental-GTL1.4.5.5.jar"
MODES = ("enabled", "absent", "off", "jvm-off", "invalid")


def copy_verified_mods(source, target, with_extras, absent):
    expected = dict(line.split(maxsplit=1) for line in (TEST / "mods.sha256").read_text("ascii").splitlines())
    if len(expected) != 71:
        raise RuntimeError("Unexpected pack manifest")
    target.mkdir()
    for jar in source.glob("*.jar"):
        name = expected.pop(hashlib.sha256(jar.read_bytes()).hexdigest(), None)
        if name:
            shutil.copyfile(jar, target / name)
        elif with_extras and jar.name not in (MOD.name, "aw-validation-only.jar"):
            if (target / jar.name).exists():
                raise RuntimeError("Mod name collision: " + jar.name)
            shutil.copyfile(jar, target / jar.name)
    if expected:
        raise RuntimeError("Missing GTL 1.4.5.5 mods: " + ", ".join(expected.values()))
    if not absent:
        shutil.copyfile(MOD, target / MOD.name)


def compile_probe(folder, mods, libs, cp, javac):
    core = mods / "gtlcore-1.2.3.4.jar"
    engine = folder / "cgse-engine-0.5.0.jar"
    with zipfile.ZipFile(core) as archive:
        engine.write_bytes(archive.read("META-INF/jars/" + engine.name))
    ae = mods / "applied-energistics-2-223794-7148487.jar"
    forge = libs / "net/minecraftforge/forge" / FORGE
    jars = [MOD, engine, core, ae, libs / "net/minecraft/client/1.20.1-20230612.114412/client-1.20.1-20230612.114412-srg.jar",
            forge / f"forge-{FORGE}-client.jar", forge / f"forge-{FORGE}-universal.jar"]
    classes = folder / "probe"
    subprocess.run([javac, "-proc:none", "--release", "17", "-encoding", "UTF-8", "-cp",
                    os.pathsep.join(map(str, cp + jars)), "-d", str(classes),
                    *map(str, (TEST / "java").glob("*.java"))], check=True, cwd=folder)
    with zipfile.ZipFile(mods / "aw-validation-only.jar", "w") as z:
        z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMixinConfigs: awprobe.mixins.json\r\n\r\n")
        z.writestr("META-INF/mods.toml", 'modLoader="lowcodefml"\nloaderVersion="[47,)"\nlicense="MIT"\n'
                   '[[mods]]\nmodId="awprobe"\nversion="1.0.0"\ndisplayName="Window validation probe"\n')
        z.writestr("awprobe.mixins.json", json.dumps(dict(required=True, minVersion="0.8.5",
                   package="probe", compatibilityLevel="JAVA_17", mixins=["Entry", "EmptyRegistry", "KeyRegistry"],
                   injectors=dict(defaultRequire=1))))
        for path in classes.rglob("*.class"):
            z.write(path, path.relative_to(classes).as_posix())


def classpath(profile, libs, client):
    paths = []
    for dep in profile["libraries"]:
        name = dep["name"]
        if ("natives-" in name and not name.endswith(":natives-windows")) or "java-objc-bridge" in name or "linux-" in name:
            continue
        path = (libs / dep["downloads"]["artifact"]["path"]).resolve()
        if not path.is_relative_to(libs) or not path.is_file():
            raise RuntimeError(f"Missing or invalid library {name}")
        paths.append(path)
    paths.append(client)
    return paths


def jvm_args(cp, libs, natives):
    modules = {"bootstraplauncher", "securejarhandler", "asm-commons", "asm-util", "asm-analysis",
               "asm-tree", "asm", "JarJarFileSystems"}
    path = [p for p in cp if p.parent.parent.name in modules]
    if len(path) != len(modules):
        raise RuntimeError("Use a merged Forge 47.4.16 profile with all Forge libraries")
    return ["-Xms256m", "-Xmx2500m", "-XX:ActiveProcessorCount=4", "-Dfile.encoding=UTF-8",
            "-Djava.awt.headless=true", "-Dfml.earlyprogresswindow=false",
            f"-Djava.library.path={natives}", f"-Djna.tmpdir={natives}",
            f"-Dorg.lwjgl.system.SharedLibraryExtractPath={natives}", f"-Dio.netty.native.workdir={natives}",
            "-Dminecraft.launcher.brand=AEWindowTest", "-Dminecraft.launcher.version=1",
            "-cp", os.pathsep.join(map(str, cp)),
            "-DignoreList=bootstraplauncher,securejarhandler,asm-commons,asm-util,asm-analysis,asm-tree,asm,"
            "JarJarFileSystems,client-extra,fmlcore,javafmllanguage,lowcodelanguage,mclanguage,forge-,1.20.1.jar",
            "-DmergeModules=jna-5.10.0.jar,jna-platform-5.10.0.jar", f"-DlibraryDirectory={libs}",
            "-p", os.pathsep.join(map(str, path)), "--add-modules", "ALL-MODULE-PATH",
            "--add-opens", "java.base/java.util.jar=cpw.mods.securejarhandler",
            "--add-opens", "java.base/java.lang.invoke=cpw.mods.securejarhandler",
            "--add-exports", "java.base/sun.security.util=cpw.mods.securejarhandler",
            "--add-exports", "jdk.naming.dns/com.sun.jndi.dns=java.naming"]


def run(mode, args, profile, libs, src, snapshot):
    with tempfile.TemporaryDirectory(prefix="probe-", dir=BUILD) as temporary:
        root = Path(temporary)
        (root / "assets").mkdir()
        mods = root / "mods"
        copy_verified_mods(args.mods, mods, args.with_extras, mode == "absent")
        client = root / "1.20.1.jar"
        shutil.copyfile(src, client)
        cp = classpath(profile, libs, client)
        java, javac = [str(args.jdk.resolve() / "bin" / exe) if args.jdk else exe for exe in ("java", "javac")]
        compile_probe(root, mods, libs, cp, javac)
        natives = root / "natives"
        natives.mkdir()
        source_natives = args.natives or next(args.version_json.parent.glob("*-natives"), None)
        if source_natives:
            for dll in source_natives.glob("*.dll"):
                if not dll.name.startswith("jna"):
                    shutil.copyfile(dll, natives / dll.name)
        config = root / "config/aewindowfix.properties"
        config.parent.mkdir()
        if args.gtl_config:
            shutil.copyfile(args.gtl_config, config.parent / "gtlcore.yaml")
        if mode in ("off", "invalid"):
            config.write_text("enabled=false\ntrace=true\n" if mode == "off" else "trace=bad\n", encoding="ascii")
        props = ["-Dprobe.mode=" + mode, "-Dprobe.nbt=" + str(snapshot)]
        if mode in ("enabled", "jvm-off"):
            props.append("-Daewindow.trace=true")
        if mode == "jvm-off":
            props.append("-Daewindow.enabled=false")
        cmd = [java, *jvm_args(cp, libs, natives), *props, "cpw.mods.bootstraplauncher.BootstrapLauncher",
               "--demo", "--version", "1.20.1", "--gameDir", str(root), "--assetsDir", str(root / "assets"),
               "--assetIndex", "5", "--launchTarget", "forgeclient", "--fml.forgeVersion", "47.4.16",
               "--fml.mcVersion", "1.20.1", "--fml.forgeGroup", "net.minecraftforge", "--fml.mcpVersion", "20230612.114412"]
        log = BUILD / f"forge-{mode}.log"
        total = len(list(mods.glob("*.jar"))) - 1 - int(mode != "absent")
        print(f"Probing {mode} with {total} pack mods + test harness", flush=True)
        with log.open("wb") as out:
            result = subprocess.run(cmd, cwd=root, stdout=out, stderr=subprocess.STDOUT,
                                    timeout=200, creationflags=subprocess.CREATE_NO_WINDOW)
        output = log.read_text(encoding="utf-8", errors="replace")
        for line in output.splitlines():
            if "[WindowProbe]" in line:
                print(line[line.index("[WindowProbe]"):])
        logged = "[AEWindowJob]" in output
        if (result.returncode or f"[WindowProbe] PASS mode={mode} " not in output
                or logged != (mode in ("enabled", "off")) or config.is_file() != (mode != "absent")):
            raise RuntimeError(f"Probe failed, see {log}")
        if logged and ("state=COMPLETED" not in output or "mode=" + ("on" if mode == "enabled" else "off") not in output):
            raise RuntimeError(f"Missing terminal job record in {log}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mods", required=True, type=Path, help="directory of original GTL 1.4.5.5 mods")
    parser.add_argument("--with-extras", action="store_true", help="also load other trusted mods from --mods")
    parser.add_argument("--gtl-config", type=Path, help="copy this gtlcore.yaml into the test folder")
    parser.add_argument("--version-json", required=True, type=Path, help="merged MC 1.20.1 + Forge 47.4.16 profile")
    parser.add_argument("--libraries", required=True, type=Path)
    parser.add_argument("--client", type=Path, help="vanilla client JAR, defaults to profile JAR")
    parser.add_argument("--jdk", type=Path)
    parser.add_argument("--natives", type=Path, help="optional extracted Windows natives")
    parser.add_argument("--modes", choices=MODES, nargs="+", default=MODES)
    args = parser.parse_args()
    if os.name != "nt":
        parser.error("This pre-main integration harness targets Windows. build.py --test is portable.")
    BUILD.mkdir(exist_ok=True)
    profile = json.loads(args.version_json.read_text(encoding="utf-8-sig"))
    src = args.client or args.version_json.with_suffix(".jar")
    if hashlib.sha1(src.read_bytes()).hexdigest() != MC_SHA1:
        parser.error("Expected the original 1.20.1 client JAR")
    with tempfile.TemporaryDirectory(prefix="roundtrip-", dir=BUILD) as exchange:
        snapshot = Path(exchange) / "in-flight.nbt"
        for mode in args.modes:
            run(mode, args, profile, args.libraries.resolve(), src, snapshot)


if __name__ == "__main__":
    main()
