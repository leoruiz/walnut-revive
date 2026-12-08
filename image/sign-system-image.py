import argparse
import hashlib
import importlib.util
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile


AVBTOOL_SHA256 = "69783733ce5e198317b02a5567cc356e898c891de872f58a963e9d5c082973c6"
BLOCK = 4096
SYSTEM_LIMIT = 2408361984


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs).stdout


def main():
    parser = argparse.ArgumentParser(description="Package a raw Frame OS ext4 image like the LineageOS 20 baseline.")
    for name in ("avbtool", "baseline", "source", "output", "key"):
        parser.add_argument(name, type=lambda path: Path(path).resolve())
    args = parser.parse_args()
    require(not args.output.exists(), "Output already exists")
    require(args.key.stat().st_mode & 0o077 == 0, "Signing key must be private (chmod 600)")
    require(hashlib.sha256(args.avbtool.read_bytes()).hexdigest() == AVBTOOL_SHA256,
            "Unexpected avbtool revision")
    sys.dont_write_bytecode = True
    spec = importlib.util.spec_from_file_location("avbtool", args.avbtool)
    avb = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(avb)

    def metadata(image):
        footer, header, descriptors, size = avb.Avb()._parse_image(
            avb.ImageHandler(str(image), read_only=True))
        trees = [d for d in descriptors if isinstance(d, avb.AvbHashtreeDescriptor)]
        props = [d for d in descriptors if isinstance(d, avb.AvbPropertyDescriptor)]
        require(footer and len(trees) == 1 and len(props) == 3 and len(descriptors) == 4,
                "Unexpected system AVB descriptors")
        tree = trees[0]
        require((tree.partition_name, tree.hash_algorithm, tree.dm_verity_version,
                 tree.data_block_size, tree.hash_block_size, tree.fec_num_roots, tree.flags)
                == ("system", "sha256", 1, BLOCK, BLOCK, 2, 0), "Unexpected hashtree format")
        require((avb.lookup_algorithm_by_type(header.algorithm_type)[0], header.flags,
                 header.rollback_index_location) == ("SHA256_RSA2048", 0, 0),
                "Unexpected vbmeta format")
        require(footer.original_image_size == tree.image_size == tree.tree_offset
                and tree.tree_offset + tree.tree_size == tree.fec_offset
                and tree.fec_offset + tree.fec_size == footer.vbmeta_offset,
                "Unexpected system image layout")
        return footer, header, tree, [(d.key, d.value.decode()) for d in props], size

    source_size = args.source.stat().st_size
    require(0 < source_size <= SYSTEM_LIMIT and source_size % BLOCK == 0,
            "Source does not fit the supported system partition")
    with args.source.open("rb") as file:
        file.seek(-64, os.SEEK_END)
        require(file.read(4) != b"AVBf", "Source must be raw ext4 without an AVB footer")

    with tempfile.TemporaryDirectory(prefix=".avb-", dir=args.output.parent) as directory:
        work = Path(directory)
        system = work / "system.img"
        fec = work / "fec"
        env = {**os.environ, "PATH": f"{work}{os.pathsep}{os.environ['PATH']}"}
        run("cc", "-O3", "-Wall", "-Wextra", "-Werror",
            Path(__file__).with_name("avb-fec.c"), "-o", fec, "-lfec", "-lcrypto")

        def avbtool(*options, **kwargs):
            return run(sys.executable, args.avbtool, *options, env=env, **kwargs)

        def max_payload(size):
            return int(avbtool("add_hashtree_footer", "--partition_size", str(size),
                               "--hash_algorithm", "sha256", "--fec_num_roots", "2",
                               "--calc_max_image_size", capture_output=True))

        system.symlink_to(args.baseline)
        avbtool("verify_image", "--image", system)
        baseline, header, _, props, baseline_size = metadata(system)
        require(max_payload(baseline_size - BLOCK) < baseline.original_image_size
                <= max_payload(baseline_size), "Sizing rule does not reproduce the upstream image")
        system.unlink()

        low, high = source_size // BLOCK, SYSTEM_LIMIT // BLOCK
        require(max_payload(high * BLOCK) >= source_size, "No room for AVB under the system limit")
        while low < high:
            mid = (low + high) // 2
            if max_payload(mid * BLOCK) < source_size:
                low = mid + 1
            else:
                high = mid
        partition_size = low * BLOCK

        shutil.copyfile(args.source, system)
        prop_args = [arg for name, value in props for arg in ("--prop", f"{name}:{value}")]
        avbtool("add_hashtree_footer", "--image", system, "--partition_name", "system",
                "--partition_size", str(partition_size), "--hash_algorithm", "sha256",
                "--block_size", str(BLOCK), "--fec_num_roots", "2",
                "--algorithm", "SHA256_RSA2048", "--key", args.key,
                "--rollback_index", str(header.rollback_index), *prop_args)

        public = work / "public.pem"
        run("openssl", "pkey", "-in", args.key, "-pubout", "-out", public)
        avbtool("verify_image", "--image", system, "--key", public)
        footer, signed_header, tree, signed_props, size = metadata(system)
        require(footer.original_image_size == source_size and size == partition_size
                and signed_header.rollback_index == header.rollback_index and signed_props == props,
                "Signed image size or build metadata differs from expectation")
        run(fec, "--verify", system, str(tree.fec_offset), str(tree.fec_size))
        run("cmp", "-n", str(source_size), args.source, system)
        avbtool("info_image", "--image", system)
        os.link(system, args.output)
        print(f"Final size: {size} bytes; headroom: {SYSTEM_LIMIT - size} bytes", flush=True)
        run("sha256sum", args.output)


if __name__ == "__main__":
    main()
