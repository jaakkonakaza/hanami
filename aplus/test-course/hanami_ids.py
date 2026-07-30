from __future__ import annotations

ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
GENERATED_ID_LENGTH = 12
FNV_OFFSET_BASIS_128 = 0x6C62272E07BB014262B821756295C58D
FNV_PRIME_128 = 0x1000000000000000000013B
UINT128_MASK = (1 << 128) - 1


def deterministic_generated_id(seed: str) -> str:
    value = FNV_OFFSET_BASIS_128
    for character in seed:
        value ^= ord(character)
        value = value * FNV_PRIME_128 & UINT128_MASK
    generated = []
    for _ in range(GENERATED_ID_LENGTH):
        value, index = divmod(value, len(ALPHABET))
        generated.append(ALPHABET[index])
    return "".join(generated)
