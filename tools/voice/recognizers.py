"""Local ASR adapters with explicit vocabulary coverage and bounded grammar caching."""
import array
import hashlib
import io
import json
import math
import re
import unicodedata
import wave
from collections import OrderedDict


def pcm(audio):
    with wave.open(io.BytesIO(audio), "rb") as wav:
        return wav.readframes(wav.getnframes())


def fold(word):
    return "".join(c for c in unicodedata.normalize("NFD", word.lower()) if unicodedata.category(c) != "Mn")


def speech_onset(raw):
    samples = array.array("h", raw)
    import sys
    if sys.byteorder != "little":
        samples.byteswap()
    # A single click or microphone-opening transient is not the start of a spoken word.
    run = 0
    for start in range(0, len(samples) - 159, 160):
        if math.sqrt(sum((v / 32768) ** 2 for v in samples[start:start + 160]) / 160) > 0.008:
            run += 1
            if run >= 5:
                return (start - 4 * 160) / 16000
        else:
            run = 0
    return None


def keep_prefix(text, words, raw):
    onset = speech_onset(raw)
    if onset is None:
        return "", "no-speech"
    if words and words[0]["start"] - onset > 0.12:
        return "", "uncovered-prefix"
    if words:
        samples = array.array("h", raw)
        import sys
        if sys.byteorder != "little":
            samples.byteswap()
        covered = bytearray((len(samples) + 159) // 160)
        for word in words:
            # Allow a margin around word boundaries because the acoustic aligner has finite frame precision.
            first = max(0, int((word["start"] - 0.06) * 100))
            last = min(len(covered), math.ceil((word.get("end", word["start"] + 0.1) + 0.06) * 100))
            covered[first:last] = bytes([1]) * max(0, last - first)
        unexplained = 0
        for i, known in enumerate(covered):
            if known:
                continue
            block = samples[i * 160:(i + 1) * 160]
            if block and sum(v * v for v in block) / len(block) > (0.008 * 32768) ** 2:
                unexplained += 1
        if unexplained > 12:
            return "", "uncovered-speech"
    return text, None


class VoskBackend:
    def __init__(self, path):
        from vosk import Model, SetLogLevel
        SetLogLevel(-1)
        self.model = Model(str(path))
        self.cache = OrderedDict()

    def grammar(self, vocabulary):
        phrases = vocabulary.get("phrases", [])
        lexicon = vocabulary.get("lexicon", {})
        if not isinstance(phrases, list) or not 1 <= len(phrases) <= 8192 or not isinstance(lexicon, dict) or len(lexicon) > 8192:
            raise ValueError("invalid command grammar")
        key = hashlib.sha256(json.dumps(vocabulary, ensure_ascii=False, sort_keys=True).encode()).digest()
        if key in self.cache:
            self.cache.move_to_end(key)
            return self.cache[key]
        accepted = {"[unk]"}
        for phrase in phrases:
            if not isinstance(phrase, str) or len(phrase) > 200:
                raise ValueError("invalid command phrase")
            words = re.sub(r"[^\w\s]", " ", phrase.lower()).split()
            restored = []
            for word in words:
                if self.model.vosk_model_find_word(word) < 0:
                    candidates = lexicon.get(fold(word), [])
                    if not isinstance(candidates, list) or len(candidates) > 8:
                        raise ValueError("invalid pronunciation hints")
                    word = next((v for v in candidates if isinstance(v, str) and len(v) <= 64
                                 and self.model.vosk_model_find_word(v) >= 0), word)
                if self.model.vosk_model_find_word(word) < 0:
                    break
                restored.append(word)
            else:
                if restored:
                    accepted.add(" ".join(restored))
        result = json.dumps(sorted(accepted), ensure_ascii=False)
        self.cache[key] = result
        while len(self.cache) > 4:
            self.cache.popitem(last=False)
        return result

    def recognize(self, audio, vocabulary):
        from vosk import KaldiRecognizer
        raw = pcm(audio)
        recognizer = KaldiRecognizer(self.model, 16000, self.grammar(vocabulary))
        recognizer.SetWords(True)
        parts = []
        # Right context finishes short commands even when the key is released immediately.
        padded = raw + bytes(8000)
        for offset in range(0, len(padded), 3200):
            if recognizer.AcceptWaveform(padded[offset:offset + 3200]):
                parts.append(json.loads(recognizer.Result()))
        parts.append(json.loads(recognizer.FinalResult()))
        text = " ".join(p.get("text", "") for p in parts).strip()
        raw_text = text
        words = [w for p in parts for w in p.get("result", [])]
        self.last_words = words
        checked, reason = keep_prefix(text, words, raw)
        warning = reason if reason in {"uncovered-prefix", "uncovered-speech"} else None
        blocked = None if warning else reason
        # Alignment is a diagnostic, not proof that the recognized command is wrong.
        if blocked:
            text = checked
        if len(text) > 256:
            text, blocked = "", "transcript-limit"
        unknown = "[unk]" in text
        if unknown:
            text = ""
        return {"text": text, "engine": "vosk", "blocked": blocked, "coverage_warning": warning, "raw_text": raw_text[:512],
                "diagnostics": {"filterReason": blocked or ("unknown_word" if unknown else "")}}


def load_cuda_libraries():
    """Loads the CUDA libraries installed into this environment (requirements-cuda.txt), if any.

    The inference library looks for them only on the system's own library path; installed with pip they lie
    inside the environment, where it never looks. Loaded here first, by their full paths, they are found.
    """
    import ctypes
    import glob
    import os
    import site
    roots = [os.path.join(p, "nvidia") for p in site.getsitepackages()]
    order = ("cuda_nvrtc", "cublas", "cudnn")
    for name in order:
        for root in roots:
            libs = sorted(glob.glob(os.path.join(root, name, "lib", "lib*.so*")), key=lambda p: ("Lt" not in p, p))
            for path in libs:
                try:
                    ctypes.CDLL(path, mode=ctypes.RTLD_GLOBAL)
                except OSError:
                    pass


def prompt(vocabulary):
    """A short context before the audio: that what follows is a spoken game command, in a few of its words."""
    if not vocabulary:
        return None
    words = [w.strip() for w in vocabulary.replace(".", ",").split(",") if w.strip()]
    return "Comando de voz do jogo: " + ", ".join(words[:24]) + "."


class WhisperBackend:
    def __init__(self, model, cache, threads, download, beam_size, device="cpu", hints="none"):
        if device in ("auto", "cuda"):
            load_cuda_libraries()
        import onnxruntime
        onnxruntime.disable_telemetry_events()
        from faster_whisper import WhisperModel
        import ctranslate2
        selected = "cuda" if device == "auto" and ctranslate2.get_cuda_device_count() > 0 else "cpu" if device == "auto" else device
        self.device = selected
        try:
            self.model = WhisperModel(model, device=selected, compute_type="float16" if selected == "cuda" else "int8", cpu_threads=threads,
                                      num_workers=1, download_root=str(cache), local_files_only=not download)
            if selected == "cuda":
                # Loading weights alone does not exercise the CUDA runtime libraries: a second of silence does.
                import numpy as np
                list(self.model.transcribe(np.zeros(16000, dtype=np.float32), language="pt", beam_size=1)[0])
        except (RuntimeError, OSError):
            if device != "auto" or selected != "cuda":
                raise
            self.device = "cpu"
            self.model = None
            self.model = WhisperModel(model, device="cpu", compute_type="int8", cpu_threads=threads,
                                      num_workers=1, download_root=str(cache), local_files_only=not download)
            print("GPU indisponível para este modelo; usando CPU.", flush=True)
        self.beam_size = beam_size
        # How the commands' words are offered to the model: as hot words (biases decoding toward them, but on
        # unclear audio makes it say them unasked), as a short context before the audio, or not at all
        self.hints = hints

    def recognize(self, audio, vocabulary):
        import numpy as np
        samples = np.frombuffer(pcm(audio), dtype="<i2").astype(np.float32) / 32768.0
        segments, info = self.model.transcribe(
            samples, language="pt", beam_size=self.beam_size, best_of=1, temperature=0,
            condition_on_previous_text=False, vad_filter=True,
            vad_parameters={"min_silence_duration_ms": 300},
            hotwords=(vocabulary or None) if self.hints == "hotwords" else None,
            initial_prompt=prompt(vocabulary) if self.hints == "prompt" else None,
            max_new_tokens=64,
        )
        decoded = list(segments)
        raw_text = " ".join(s.text.strip() for s in decoded).strip()[:512]
        diagnostics = {"durationAfterVad": getattr(info, "duration_after_vad", None),
                       "segments": [{"noSpeechProbability": s.no_speech_prob, "averageLogProbability": s.avg_logprob,
                                     "tokens": len(s.tokens)} for s in decoded[:8]]}
        if any(len(s.tokens) >= 62 for s in decoded):
            return {"text": "", "engine": "whisper", "blocked": "decoder-limit", "raw_text": raw_text, "diagnostics": {**diagnostics, "filterReason": "decoder_limit"}}
        text = " ".join(s.text.strip() for s in decoded if s.no_speech_prob < 0.6 and s.avg_logprob > -1.0).strip()
        kept = sum(s.no_speech_prob < 0.6 and s.avg_logprob > -1.0 for s in decoded)
        diagnostics["filterReason"] = "no_segments_after_vad_or_decoding" if not decoded else "all_segments_below_confidence_threshold" if not kept else "some_segments_below_confidence_threshold" if kept < len(decoded) else ""
        if len(text) > 256:
            return {"text": "", "engine": "whisper", "blocked": "transcript-limit", "raw_text": raw_text, "diagnostics": {**diagnostics, "filterReason": "transcript_limit"}}
        return {"text": text, "engine": "whisper", "blocked": None, "raw_text": raw_text, "diagnostics": diagnostics}
