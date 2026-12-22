#!/usr/bin/env python3
"""Build or verify the opt-in Portuguese preview assets from pinned FrequencyWords inputs."""

import argparse
import json
from pathlib import Path
import re
import unicodedata

from data_pipeline import ASSETS, DATA, pair_tsv, sha, word_tsv

SNAPSHOT = '525f9b560de45753a5ea01069454e72e9aa541c6'
SOURCES = {
    'pt-BR': ('pt_br', 'a61d6f2ede97c5daad5fb3907b72a228f0aff12668be6d24da590d20804fa611'),
    'pt-PT': ('pt', 'f97704382f97273ff59488b1885e7ac90d20f81fd92e5fbad3e3ce43633f495c'),
}
WORD = re.compile(r'[a-zàáâãéêíóôõúüç]{1,24}')
ONE_LETTER = frozenset('aoeéà')
# Reviewed accent errors only. Don't infer that valid pais, pode or por are mistakes.
OMIT = frozenset('nao nâo voce voçê voces voçês acao acoes aviao avioes coracao coracoes facil dificil otimo otima parabens onibus tambem alguem ninguem'.split())
OTHER_LOCALE = {
    'pt-BR': frozenset('autocarro autocarros telemóvel telemóveis ficheiro ficheiros ecrã ecrãs'.split()),
    'pt-PT': frozenset('ônibus'.split()),
}
MAX_WORDS = 16000

def build(source_dir, output, check):
    metadata = {}
    cues = json.loads((DATA / 'portuguese_followers.json').read_text(encoding='utf-8'))
    for locale, (source, digest) in SOURCES.items():
        filename = f'{source}_50k.txt'
        data = (source_dir / filename).read_bytes()
        if sha(data) != digest:
            raise ValueError(f'Unexpected source digest: {filename}')
        counts = {}
        for line in data.decode('utf-8').splitlines():
            raw, count = line.rsplit(' ', 1)
            word = unicodedata.normalize('NFC', raw)
            if WORD.fullmatch(word) and (len(word) > 1 or word in ONE_LETTER) and word not in OMIT | OTHER_LOCALE[locale]:
                counts[word] = max(counts.get(word, 0), int(count))
        rows = sorted(counts.items(), key=lambda row: (-row[1], row[0]))[:MAX_WORDS]
        vocab = {word for word, _ in rows}
        pairs = sorted((cues['shared'] | cues[locale]).items())
        for left, followers in pairs:
            if (left not in vocab or not 1 <= len(followers) <= 4 or len(set(followers)) != len(followers) or
                    any(right not in vocab or left == right for right in followers)):
                raise ValueError(f'Invalid authored followers for {locale}: {left} -> {followers}')
        assets = {f'words_{locale}.tsv': word_tsv(rows), f'pairs_{locale}.tsv': pair_tsv(pairs)}
        metadata[locale] = {
            'frequency_source': f'https://github.com/hermitdave/FrequencyWords/blob/{SNAPSHOT}/content/2018/{source}/{filename}',
            'source_sha256': digest, 'words': len(rows), 'authored_contexts': len(pairs),
            'assets': {name: sha(payload) for name, payload in assets.items()},
        }
        for name, payload in assets.items():
            save(output / name, payload, check)
    manifest = {'schema': 1, 'dictionary_license': 'CC-BY-SA-4.0', 'followers': 'Project-authored chat choices, not corpus counts',
                'locales': metadata}
    save(output / 'portuguese-provenance.json', (json.dumps(manifest, indent=2) + '\n').encode(), check)

def save(path, payload, check):
    if check:
        if path.read_bytes() != payload:
            raise ValueError(f'Asset differs: {path.name}')
    else:
        path.write_bytes(payload)

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source_dir', type=Path)
    parser.add_argument('--output', default=ASSETS, type=Path)
    parser.add_argument('--check', action='store_true')
    args = parser.parse_args()
    build(args.source_dir, args.output, args.check)
