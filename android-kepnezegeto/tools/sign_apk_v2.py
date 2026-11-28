#!/usr/bin/env python3
"""APK aláírása APK Signature Scheme v2-vel (RSA, SHA-256), Android SDK nélkül.

Használat:
    sign_apk_v2.py <aláíratlan.apk> <kulcs.p12> <jelszófájl> <kimenet.apk>

Az aláíratlan APK-nak már zipalign-oltnak kell lennie (az AGP így készíti).
Android 7.0+ (minSdk 24+) eszközökön elég a v2 aláírás.
"""
import hashlib
import struct
import sys

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding, rsa
from cryptography.hazmat.primitives.serialization import pkcs12

EOCD_MAGIC = 0x06054B50
APK_SIG_BLOCK_MAGIC = b"APK Sig Block 42"
V2_BLOCK_ID = 0x7109871A
SIG_RSA_PKCS1_SHA256 = 0x0103
CHUNK = 1024 * 1024


def u32(v):
    return struct.pack("<I", v)


def u64(v):
    return struct.pack("<Q", v)


def lp(b):
    """uint32 hosszelőtag + tartalom."""
    return u32(len(b)) + b


def find_eocd(data):
    # Az EOCD legalább 22 bájt, a megjegyzés legfeljebb 65535.
    start = max(0, len(data) - 22 - 0xFFFF)
    for i in range(len(data) - 22, start - 1, -1):
        if struct.unpack_from("<I", data, i)[0] == EOCD_MAGIC:
            comment_len = struct.unpack_from("<H", data, i + 20)[0]
            if i + 22 + comment_len == len(data):
                return i
    raise ValueError("Nem található a ZIP vége (EOCD)")


def chunked_digest(sections):
    chunk_digests = []
    for sec in sections:
        for off in range(0, len(sec), CHUNK):
            part = sec[off:off + CHUNK]
            chunk_digests.append(hashlib.sha256(b"\xa5" + u32(len(part)) + part).digest())
    return hashlib.sha256(b"\x5a" + u32(len(chunk_digests)) + b"".join(chunk_digests)).digest()


def sign(apk, key, cert_der):
    eocd = find_eocd(apk)
    cd_size, cd_offset = struct.unpack_from("<II", apk, eocd + 12)
    if cd_offset + cd_size != eocd:
        raise ValueError("A központi könyvtár nem közvetlenül az EOCD előtt van")
    if apk[cd_offset - 16:cd_offset] == APK_SIG_BLOCK_MAGIC:
        raise ValueError("Az APK már alá van írva (v2+ blokk)")

    section_a = apk[:cd_offset]
    section_c = apk[cd_offset:eocd]
    section_d = apk[eocd:]  # az eredeti CD-eltolással: ez a blokk helye lesz

    digest = chunked_digest([section_a, section_c, section_d])

    digests = lp(lp(u32(SIG_RSA_PKCS1_SHA256) + lp(digest)))
    certificates = lp(lp(cert_der))
    additional_attributes = lp(b"")
    signed_data = digests + certificates + additional_attributes

    signature = key.sign(signed_data, padding.PKCS1v15(), hashes.SHA256())
    public_key = key.public_key().public_bytes(
        serialization.Encoding.DER, serialization.PublicFormat.SubjectPublicKeyInfo
    )
    signer = lp(signed_data) + lp(lp(u32(SIG_RSA_PKCS1_SHA256) + lp(signature))) + lp(public_key)
    v2_value = lp(lp(signer))

    pair = u32(V2_BLOCK_ID) + v2_value
    pairs = u64(len(pair)) + pair
    block_size = len(pairs) + 8 + 16
    block = u64(block_size) + pairs + u64(block_size) + APK_SIG_BLOCK_MAGIC

    new_eocd = bytearray(section_d)
    struct.pack_into("<I", new_eocd, 16, cd_offset + len(block))
    return section_a + block + section_c + bytes(new_eocd)


def main():
    if len(sys.argv) != 5:
        print(__doc__)
        sys.exit(2)
    src, p12_path, pw_path, out = sys.argv[1:]
    with open(pw_path, "rb") as f:
        password = f.read().strip()
    with open(p12_path, "rb") as f:
        key, cert, _ = pkcs12.load_key_and_certificates(f.read(), password)
    if not isinstance(key, rsa.RSAPrivateKey) or cert is None:
        raise SystemExit("RSA kulcs és tanúsítvány szükséges a .p12 fájlban")
    with open(src, "rb") as f:
        apk = f.read()
    signed = sign(apk, key, cert.public_bytes(serialization.Encoding.DER))
    with open(out, "wb") as f:
        f.write(signed)
    fp = hashlib.sha256(cert.public_bytes(serialization.Encoding.DER)).hexdigest()
    print(f"Aláírva: {out}\nTanúsítvány SHA-256: {fp}")


if __name__ == "__main__":
    main()
