# Builds the same RSA signing key and certificate every time from the secret phrase in SEED,
# so every APK build is signed with an identical certificate without storing a key file.
import os, hashlib, datetime, sys
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding
from cryptography import x509
from cryptography.x509.oid import NameOID
from cryptography.hazmat.primitives.serialization import pkcs12

seed = os.environ['SEED'].encode()
ctr = [0]
def rand_bits(n):
    out = b''
    while len(out) * 8 < n:
        out += hashlib.sha256(b'A-R signing v1|' + seed + b'|' + str(ctr[0]).encode()).digest(); ctr[0] += 1
    return int.from_bytes(out, 'big') >> (len(out) * 8 - n)
SMALL = [p for p in range(3, 2000) if all(p % q for q in range(2, int(p ** 0.5) + 1))]
def is_prime(n):
    for p in SMALL:
        if n % p == 0: return n == p
    d, s = n - 1, 0
    while d % 2 == 0: d //= 2; s += 1
    for i in range(40):
        a = 2 + rand_bits(64) % (n - 3)
        x = pow(a, d, n)
        if x in (1, n - 1): continue
        for _ in range(s - 1):
            x = pow(x, 2, n)
            if x == n - 1: break
        else: return False
    return True
def prime(bits):
    while True:
        c = rand_bits(bits) | (3 << (bits - 2)) | 1
        if is_prime(c) and (c - 1) % 65537 != 0: return c
e = 65537
p = prime(1024); q = prime(1024)
if p < q: p, q = q, p
phi = (p - 1) * (q - 1); d = pow(e, -1, phi)
priv = rsa.RSAPrivateNumbers(p, q, d, d % (p - 1), d % (q - 1), pow(q, -1, p), rsa.RSAPublicNumbers(e, p * q)).private_key()
name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, 'A-R Sheet Analyser'), x509.NameAttribute(NameOID.COUNTRY_NAME, 'EG')])
cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name).public_key(priv.public_key()).serial_number(20260101)
        .not_valid_before(datetime.datetime(2026, 1, 1)).not_valid_after(datetime.datetime(2060, 1, 1)).sign(priv, hashes.SHA256()))
out = sys.argv[1] if len(sys.argv) > 1 else 'ar.p12'
open(out, 'wb').write(pkcs12.serialize_key_and_certificates(b'ar', priv, cert, None, serialization.BestAvailableEncryption(seed)))
print('cert sha256:', hashlib.sha256(cert.public_bytes(serialization.Encoding.DER)).hexdigest()[:16])
