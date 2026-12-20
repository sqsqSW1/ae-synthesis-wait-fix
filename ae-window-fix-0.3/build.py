"""Build and test against the exact libraries used by GTL 1.4.5.5. Python 3.10+, JDK 17."""
from __future__ import annotations

import argparse
import hashlib
from http.client import HTTPException
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parent
BUILD = ROOT / "build"
DIST = ROOT / "dist"
PACK = "https://edge.forgecdn.net/files/10304/361/GregTech-Leisure-1.4.5.5.zip"
PACK_HASH = "937e0fa2970823e3b10c82911d6965fa86e92ac62ccd760ca2295dda547e9fa6"
CORE_HASH = "2ec9eda8cb0b54637c0a68d485cb1d3173bfe68358ddf74f5315cb16cadf62dd"
ENGINE_HASH = "a940150e073155d4712872a53498e24ea4cb15fbd20e3344092a896f2d170304"
NAME = "AE-Window-Fix-0.3.0-experimental-GTL1.4.5.5.jar"
UPSTREAM = "https://raw.githubusercontent.com/autumn-2-net/CGSE_CORE/f8c79940ed42240c2383aa9e2b673869d25c52e5/"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def checked(data, expected, name):
    if sha(data) != expected:
        raise SystemExit(f"SHA256 mismatch: {name} ({sha(data)})")
    return data


def obtain(path, expected, fetch, urls):
    if path.is_file():
        checked(path.read_bytes(), expected, path.name)
        return path
    if not fetch:
        raise SystemExit(f"Missing {path}, pass --fetch or supply local libraries / GTLCore")
    path.parent.mkdir(parents=True, exist_ok=True)
    for url in urls:
        print("Fetch", url, flush=True)
        try:
            request = urllib.request.Request(url, headers={"User-Agent": "AE-Window-Fix/0.3.0 (build dependency verification)"})
            with urllib.request.urlopen(request, timeout=45) as stream:
                data = bytearray()
                while len(data) < 48 * 1024 * 1024:
                    chunk = stream.read(256 * 1024)
                    if not chunk:
                        break
                    data.extend(chunk)
                    if len(data) % (4 * 1024 * 1024) == 0:
                        print(f"  {len(data)//(1024*1024)} MiB", flush=True)
            if sha(data) != expected:
                print(f"Ignoring mismatched response for {path.name}", flush=True)
                continue
            path.write_bytes(data)
            return path
        except (OSError, HTTPException) as exc:
            print(exc)
    raise SystemExit(f"Cannot download {path.name}")


def dependencies(args):
    core = args.core or BUILD / "gtlcore-1.2.3.4.jar"
    if args.pack or (not args.core and not core.exists()):
        archive = args.pack or obtain(BUILD / "gtl.zip", PACK_HASH, args.fetch,
                                      [PACK, PACK.replace("edge.", "mediafilez.")])
        with zipfile.ZipFile(archive) as z:
            data = z.read(".minecraft/mods/gtlcore-1.2.3.4.jar")
        core.write_bytes(checked(data, CORE_HASH, core.name))
    checked(core.read_bytes(), CORE_HASH, core.name)
    engine = BUILD / "cgse-engine-0.5.0.jar"
    with zipfile.ZipFile(core) as z:
        data = z.read("META-INF/jars/" + engine.name)
    engine.write_bytes(checked(data, ENGINE_HASH, engine.name))

    paths = [core.resolve(), engine]
    for line in (ROOT / "dependencies.lock").read_text(encoding="utf-8").splitlines():
        digest, rel = line.split()
        local = args.libraries / rel if args.libraries else None
        path = local if local and local.is_file() else BUILD / "libraries" / rel
        hosts = ["https://maven.minecraftforge.net/", "https://repo.maven.apache.org/maven2/",
                 "https://libraries.minecraft.net/"]
        if rel.startswith("net/minecraft/"):
            hosts.reverse()
        elif not rel.startswith(("net/minecraftforge/", "org/spongepowered/")):
            hosts[0], hosts[1] = hosts[1], hosts[0]
        if rel.startswith(("org/spongepowered/", "net/minecraftforge/")):
            hosts.insert(1, "https://repo.spongepowered.org/repository/maven-public/")
        paths.append(obtain(path, digest, args.fetch, [host + rel for host in hosts]).resolve())
    return paths


def cp(paths):
    return os.pathsep.join(map(str, paths))


def upstream_sources(args, folder):
    paths = []
    for line in (ROOT / "src/test/upstream.sha256").read_text(encoding="ascii").splitlines():
        digest, rel = line.split()
        source = args.upstream / rel
        if source.is_file():
            data = checked(source.read_bytes().replace(b"\r\n", b"\n"), digest, rel)
        else:
            data = obtain(BUILD / "upstream" / rel, digest, args.fetch, [UPSTREAM + rel]).read_bytes()
        path = folder / Path(rel).name
        path.write_bytes(data)
        paths.append(path)
    return paths


def compile_java(javac, folder, output, deps, extra=()):
    output.mkdir(parents=True, exist_ok=True)
    sources = sorted((ROOT / folder).rglob("*.java")) + list(extra)
    subprocess.run([javac, "--release", "17", "-encoding", "UTF-8", "-proc:none",
                    "-g:source,lines", "-classpath", cp(deps), "-d", str(output),
                    *map(str, sources)], check=True, cwd=BUILD)


def package(classes, jar):
    files = {"META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\r\nMixinConfigs: aewindow.mixins.json\r\n"
             b"Implementation-Version: 0.3.0\r\nAutomatic-Module-Name: dev.aewindow.fix\r\n\r\n",
             "META-INF/LICENSE": (ROOT.parent / "LICENSE").read_bytes().replace(b"\r\n", b"\n")}
    for tree in (classes, ROOT / "src/main/resources"):
        for path in sorted(tree.rglob("*")):
            if path.is_file():
                name = path.relative_to(tree).as_posix()
                if name in files or (name.endswith(".class") and not name.startswith("dev/aewindow/")):
                    raise SystemExit("Unexpected entry: " + name)
                data = path.read_bytes()
                files[name] = data if name.endswith(".class") else data.replace(b"\r\n", b"\n")
    with zipfile.ZipFile(jar, "w") as archive:
        for name, data in files.items():
            info = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            archive.writestr(info, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    with zipfile.ZipFile(jar) as z:
        if z.testzip() or set(z.namelist()) != set(files):
            raise SystemExit("JAR verification failed")


def main():
    parser = argparse.ArgumentParser()
    source = parser.add_mutually_exclusive_group()
    source.add_argument("--core", type=Path, help="gtlcore-1.2.3.4.jar")
    source.add_argument("--pack", type=Path, help="CurseForge GTL 1.4.5.5 ZIP")
    parser.add_argument("--libraries", type=Path, help=".minecraft/libraries")
    parser.add_argument("--jdk", type=Path, help="JDK home (defaults to PATH)")
    parser.add_argument("--fetch", action="store_true", help="download missing dependencies into build/")
    parser.add_argument("--test", action="store_true", help="run baseline and real Mixin regression tests")
    parser.add_argument("--cases", type=int, default=250, help="random orders in each test mode (default: 250)")
    parser.add_argument("--upstream", nargs="?", type=Path, const=BUILD / "upstream",
                        help="also run 28 pinned CGSE suites, from a checkout or with --fetch")
    args = parser.parse_args()
    if not 1 <= args.cases <= 100000:
        parser.error("--cases must be between 1 and 100000")
    if args.upstream and not args.test:
        parser.error("--upstream requires --test")
    BUILD.mkdir(exist_ok=True)
    deps = dependencies(args)
    java, javac = [str(args.jdk.resolve() / "bin" / exe) if args.jdk else exe for exe in ("java", "javac")]
    with tempfile.TemporaryDirectory(dir=BUILD) as temp:
        folder = Path(temp)
        classes, jar, tests = folder / "classes", folder / NAME, folder / "test"
        compile_java(javac, "src/main/java", classes, deps)
        package(classes, jar)
        if args.test:
            subprocess.run([sys.executable, "-B", "-m", "unittest", "discover", "-s", "tools",
                            "-p", "test_*.py"], check=True, cwd=ROOT)
            extra = upstream_sources(args, folder) if args.upstream else []
            suites = [p.stem for p in extra if p.stem.endswith("Test")]
            compile_java(javac, "src/test/java", tests, [jar, *deps], extra)
            shutil.copytree(ROOT / "src/test/resources", tests, dirs_exist_ok=True)
            for mode in ("baseline", "patched", "disabled", "unsupported"):
                libraries = deps[1:] if mode == "unsupported" else deps
                upstream = suites if mode in ("baseline", "patched") else []
                subprocess.run([java, "-Xmx768m", "-ea", "-Dfile.encoding=UTF-8", f"-Daewindow.cases={args.cases}",
                                "-Daewindow.enabled=" +
                                ("false" if mode == "disabled" else "true"),
                                "-cp", cp([tests, jar, *libraries]), "harness.Boot", mode, *upstream],
                               check=True, cwd=BUILD)
        DIST.mkdir(exist_ok=True)
        shutil.copyfile(jar, DIST / NAME)
    digest = sha((DIST / NAME).read_bytes())
    (DIST / (NAME + ".sha256")).write_bytes(f"{digest}  {NAME}\n".encode("ascii"))
    print(f"OK {NAME}  sha256={digest}")


if __name__ == "__main__":
    main()
