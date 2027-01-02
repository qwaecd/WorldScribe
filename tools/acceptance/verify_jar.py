"""Check the packaged mod, and compile an independent consumer from an empty temporary folder."""
from io import BytesIO
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile

HOST = "cn/qwaecd/worldscribe/"


def check_embedded(archive, bundle):
    metadata = json.loads(archive.read("META-INF/jarjar/metadata.json"))["jars"]
    paths = [item["path"] for item in metadata]
    assert sorted(paths) == sorted(name for name in archive.namelist() if name.endswith(".jar"))
    drivers = [p for p in paths if p.startswith("META-INF/jarjar/sqlite-jdbc-")]
    assert len(drivers) == 1
    addons = set(paths) - set(drivers)
    expected = {"create", "sable", "aeronautics"} if bundle else set()
    assert len(addons) == len(expected), addons
    for kind in expected:
        path, = [p for p in addons if p.startswith(f"META-INF/jarjar/worldscribe-{kind}-")]
        with ZipFile(BytesIO(archive.read(path))) as addon:
            assert addon.testzip() is None
            assert f'modId="ws_{kind}"' in addon.read("META-INF/neoforge.mods.toml").decode()
            assert any(n.startswith(HOST + kind + "/") and n.endswith(".class") for n in addon.namelist())
            if kind != "sable":
                assert f"ws_{kind}.mixins.json" in addon.namelist()
            assert not any(n.endswith(".jar") or "mctest" in n.lower() for n in addon.namelist())


def check_jar(jar):
    with ZipFile(jar) as archive:
        names = archive.namelist()
        assert len(names) == len(set(names))
        assert "META-INF/neoforge.mods.toml" in names and "worldscribe.mixins.json" in names
        check_embedded(archive, Path(jar).name.endswith("-bundle.jar"))
        assert not any(n.startswith(("acceptance/", "fixture/", "org/sqlite/")) for n in names)
        for name in names:
            if not name.startswith(HOST) or not name.endswith(".class"):
                continue
            package = name.removeprefix(HOST)
            bytecode = archive.read(name)
            forbidden = ["com/simibubi/create/", "dev/ryanhcode/sable/",
                         "dev/eriksonn/aeronautics/", "dev/simulated_team/simulated/"]
            if package.startswith(("core/", "storage/", "api/")) and not package.startswith("api/neoforge/"):
                forbidden += ["net/minecraft/", "net/neoforged/", HOST + "api/neoforge/"]
            if package.startswith(("core/", "capture/", "mixin/", "command/", "api/")):
                forbidden += [HOST + "storage/", "java/sql/", "org/sqlite/"]
            if package.startswith(("capture/", "mixin/", "command/")) or (
                    package.startswith("api/") and not package.startswith("api/neoforge/")):
                forbidden += [HOST + "core/", HOST + "bootstrap/"]
            for path in forbidden:
                assert path.encode() not in bytecode, (name, path)


def compile_consumer(jar):
    jdk = Path(os.environ["JAVA_HOME"]) / "bin"
    with tempfile.TemporaryDirectory(prefix="worldscribe-consumer-") as tmp:
        cwd = Path(tmp)
        shutil.copyfile(jar, cwd / "host.jar")
        shutil.copyfile(Path(__file__).parent / "consumer/ApiCheck.java", cwd / "ApiCheck.java")
        subprocess.run([jdk / "javac", "--release", "21", "-proc:none", "-cp", "host.jar",
                        "-d", "classes", "ApiCheck.java"], cwd=cwd, check=True)
        subprocess.run([jdk / "jar", "cf", "addon.jar", "-C", "classes", "."], cwd=cwd, check=True)
        with ZipFile(cwd / "addon.jar") as addon:
            assert [p for p in addon.namelist() if p.endswith(".class")] == ["acceptance/ApiCheck.class"]
        print("PASS", cwd, "host.jar -> independent addon.jar")


if __name__ == "__main__":
    if not __debug__:
        raise RuntimeError("assertions must be enabled")
    check_jar(sys.argv[1])
    compile_consumer(sys.argv[1])
