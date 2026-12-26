"""Build independent demonstration jars using only a release jar and the NeoForge dev classpath."""
import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import tempfile
from zipfile import ZipFile, ZIP_DEFLATED, ZipInfo

ROOT = Path(__file__).resolve().parent
DEPS = {"p5_target": [], "p5_notes": ["host", "p5_target"],
        "p5_controls": ["host", "p5_target"], "p5_spaces": ["host"]}


def build(module, paths, libraries, output):
    source = ROOT / module
    jar = output / (module + ".jar")
    cp = os.pathsep.join(map(str, libraries + [paths[dep] for dep in DEPS[module]]))
    with tempfile.TemporaryDirectory(dir=output) as work:
        classes = Path(work) / "classes"
        args = Path(work) / "args.txt"
        args.write_text('-classpath "' + cp.replace("\\", "/") + '"', encoding="utf-8")
        subprocess.run([Path(os.environ["JAVA_HOME"]) / "bin/javac", "--release", "21",
                        "-encoding", "UTF-8", "-proc:none", "-d", classes, "@" + str(args),
                        *sorted(source.glob("*.java"))], cwd=work, check=True)
        with ZipFile(jar, "w") as package:
            def add(name, data):
                package.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)

            add("META-INF/neoforge.mods.toml", (source / "neoforge.mods.toml").read_bytes())
            for file in sorted(classes.rglob("*.class")):
                name = file.relative_to(classes).as_posix()
                code = file.read_bytes()
                if not name.startswith("example/") or re.search(rb"cn/qwaecd/worldscribe/(?!api/)", code):
                    raise ValueError("Unexpected dependency or packaged class " + name)
                add(name, code)
    print(hashlib.sha256(jar.read_bytes()).hexdigest(), jar, flush=True)
    paths[module] = jar


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("host", type=Path)
    parser.add_argument("game", type=Path)
    parser.add_argument("classpath", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("modules", nargs="*")
    options = parser.parse_args()
    out = options.output.resolve()
    out.mkdir(parents=True, exist_ok=True)
    deps = {"host": options.host.resolve(), "p5_target": out / "p5_target.jar"}
    libs = [options.game.resolve()]
    for line in options.classpath.read_text(encoding="utf-8-sig").splitlines():
        if not line.strip():
            continue
        lib = Path(line).resolve()
        if not lib.is_file() or lib.name.startswith(("worldscribe-", "audit-", "mctest-")):
            raise ValueError("Use only NeoForge platform libraries: " + str(lib))
        libs.append(lib)
    for name in options.modules or DEPS:
        if name not in DEPS:
            parser.error("Unknown module " + name)
        build(name, deps, libs, out)
