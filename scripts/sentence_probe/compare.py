"""Offline comparison. Model files and public test corpus stay in build/sbd."""
import argparse
from collections import defaultdict
from pathlib import Path
import re
import subprocess

import numpy as np
import onnxruntime as ort

ROOT = Path(__file__).resolve().parents[2]
FILES = ROOT / "build/sbd"
FIXTURE = ROOT / "app/src/androidTest/assets/sentence-probe.tsv"


def utf16(text):
    return len(text.encode("utf-16-le")) // 2


def offsets(csv):
    return {int(x) for x in csv.split(",") if x}


def cases():
    for line in FIXTURE.read_text("utf8").splitlines():
        category, marked = line.split("\t")
        yield category, marked.split("|")
    gum = (FILES / "gum.conllu").read_text("utf8")
    for doc in re.split(r"^# newdoc id = ", gum, flags=re.M):
        if not doc.startswith("GUM_fiction_"):
            continue
        for paragraph in re.split(r"^# newpar$", doc, flags=re.M):
            lines = re.findall(r"^# text = (.+)$", paragraph, re.M)
            if lines:
                yield "fiction", lines


def neural(session, text):
    # NNSplit defaults for one paragraph per batch. Average probabilities
    # across overlapping windows before applying the sentence threshold.
    data = text.encode()
    raw = np.pad(np.frombuffer(data, np.uint8), (5, 5 + len(data) % 2))
    sums = np.zeros(len(raw))
    counts = np.zeros(len(raw))
    last = max(len(raw) - 500, 0)
    for start in [*range(0, last, 250), last]:
        window = slice(start, start + 500)
        logits = session.run(None, {"input": raw[window][None, :]})[0][0, :, 0]
        sums[window] += 1 / (1 + np.exp(-logits))
        counts[window] += 1
    probabilities = (sums / counts)[5:5 + len(data)]
    result = set()
    for end in np.flatnonzero(probabilities > 0.8):
        prefix = data[:end + 1].decode("utf8")
        start = len(text) - len(text[len(prefix):].lstrip())
        if 0 < start < len(text):
            result.add(utf16(text[:start]))
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--java", default="java")
    parser.add_argument("--pixel", type=Path)
    args = parser.parse_args()
    samples = list(cases())
    texts = [" ".join(sentences) for _, sentences in samples]
    definitions = (ROOT / "shared/src/commonMain/kotlin/shared/ReaderExtrasModels.kt").read_text("utf8")
    block = definitions.split("val readerTtsSentenceBoundary = Regex(", 1)[1].split("\n)", 1)[0]
    regex = "".join(re.findall('"""(.*?)"""', block))
    assert regex
    java = subprocess.run([args.java, "-cp", str(FILES / "*"), str(Path(__file__).with_name("Compare.java")), regex],
                          input="\n".join(texts) + "\n", check=True, encoding="utf8", stdout=subprocess.PIPE)
    rows = java.stdout.splitlines()
    assert len(rows) == len(samples)
    options = ort.SessionOptions()
    options.intra_op_num_threads = 1
    session = ort.InferenceSession(str(FILES / "split.onnx"), options, providers=["CPUExecutionProvider"])
    pixel = {}
    if args.pixel:
        for language, values in re.findall(r"probe=([\w-]+)=([0-9,;]*)#", args.pixel.read_text("utf8")):
            pixel[language] = [offsets(x) for x in values.split(";")]
            assert len(pixel[language]) == sum(k != "fiction" for k, _ in samples)
        assert "en" in pixel
    scores = defaultdict(lambda: [0, 0, 0, 0, 0])
    for i, ((category, sentences), text, row) in enumerate(zip(samples, texts, rows)):
        expected = {utf16(" ".join(sentences[:j])) + 1 for j in range(1, len(sentences))}
        guesses = dict(zip(["JDK", "ICU", "ICU-standard", "OpenNLP", "TTS-regex"], map(offsets, row.split(";")), strict=True))
        guesses["NNSplit"] = neural(session, text)
        if category != "fiction":
            guesses.update({"Pixel-" + lang: values[i] for lang, values in pixel.items()})
        # Only allow a veto on ambiguous period boundaries. No model can
        # introduce a new split. This small title list is a fitted baseline.
        base = guesses.get("Pixel-en", guesses["ICU"])
        standard = guesses.get("Pixel-en-US-u-ss-standard", guesses["ICU-standard"])
        candidates = {utf16(text[:m.end()]) for m in re.finditer(
            r"\b(?:[A-Z][a-z]{0,5}|[A-Z](?:\.[A-Z])+)\.\s+(?=[A-Z])", text)}
        titles = {utf16(text[:m.end()]) for m in re.finditer(
            r"\b(?:St|Messrs|Lieut|Mr|Mrs|Ms|Dr|Prof|Capt|Sgt|Rev|Hon|Gen|Col|Mlle|Rt)\.\s+(?=[A-Z])", text)}
        guesses["titles"] = standard - titles
        guesses["standard-veto-TTS"] = standard - (candidates - guesses["TTS-regex"])
        for name in ("OpenNLP", "NNSplit"):
            guesses["veto-" + name] = base - (candidates - guesses[name])
            guesses["standard-veto-" + name] = standard - (candidates - guesses[name])
        for model, predicted in guesses.items():
            for group in ([category] if category == "fiction" else ["challenge", category]):
                score = scores[model, group]
                score[0] += len(predicted - expected)
                score[1] += len(expected - predicted)
                score[2] += len(expected)
                score[3] += int(predicted == expected)
                score[4] += 1
        if i < 3 or (category != "fiction" and pixel and guesses["Pixel-en"] != expected):
            print(text, "gold", sorted(expected), {k: sorted(v) for k, v in guesses.items()})
    print("model group false_splits missed_splits gold_splits exact_passages total_passages loss")
    for (model, group), counts in sorted(scores.items()):
        print(model, group, *counts, f"{counts[0] + 0.3 * counts[1]:.1f}")


if __name__ == "__main__":
    main()
