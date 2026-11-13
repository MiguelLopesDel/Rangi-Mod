"""Regression checks for incomplete audio, accent restoration and endpoint boundaries."""
import io
import json
import struct
import sys
import types
import unittest
import wave
from collections import OrderedDict
from unittest.mock import patch
from recognizers import VoskBackend, WhisperBackend, keep_prefix


class Vocabulary:
    def __init__(self):
        self.calls = 0

    def vosk_model_find_word(self, word):
        self.calls += 1
        return 1 if word in {"não", "arremessar", "agora", "coração", "selecionar"} else -1


class RecognitionGuardsTest(unittest.TestCase):
    def backend(self):
        backend = VoskBackend.__new__(VoskBackend)
        backend.model = Vocabulary()
        backend.cache = OrderedDict()
        return backend

    def test_accent_restoration_keeps_negation_in_grammar(self):
        backend = self.backend()
        out = backend.grammar({"phrases": ["nao arremessar agora", "selecionar coracao"],
                               "lexicon": {"nao": ["não"], "coracao": ["coração"]}})
        self.assertIn("não arremessar agora", json.loads(out))
        self.assertIn("selecionar coração", json.loads(out))

    def test_same_vocabulary_reuses_prepared_grammar(self):
        backend = self.backend()
        vocabulary = {"phrases": ["arremessar agora"], "lexicon": {}}
        backend.grammar(vocabulary)
        calls = backend.model.calls
        backend.grammar(vocabulary)
        self.assertEqual(calls, backend.model.calls)

    def test_rejects_a_missing_spoken_prefix(self):
        raw = bytes(3200) + struct.pack("<h", 12000) * 16000
        text, reason = keep_prefix("arremessar agora", [{"start": 0.4}], raw)
        self.assertEqual("", text)
        self.assertEqual("uncovered-prefix", reason)
        self.assertEqual(("não arremessar agora", None), keep_prefix("não arremessar agora", [{"start": 0.12, "end": 1.1}], raw))

    def test_opening_click_does_not_become_a_missing_spoken_prefix(self):
        raw = struct.pack("<h", 16000) * 160 + bytes(9280) + struct.pack("<h", 12000) * 12800
        words = [{"start": 0.3, "end": 1.1}]
        self.assertEqual(("garimpo", None), keep_prefix("garimpo", words, raw))

    def test_a_click_without_sustained_audio_is_not_speech(self):
        raw = struct.pack("<h", 16000) * 160 + bytes(32000)
        self.assertEqual(("", "no-speech"), keep_prefix("garimpo", [{"start": 0.3}], raw))

    def test_a_missing_middle_word_is_rejected(self):
        raw = struct.pack("<h", 12000) * 32000
        words = [{"start": 0.03, "end": 0.4}, {"start": 1.0, "end": 2.0}]
        self.assertEqual(("", "uncovered-speech"), keep_prefix("selecionar petrificar", words, raw))

    def test_silence_cannot_become_a_command(self):
        self.assertEqual(("", "no-speech"), keep_prefix("arremessar agora", [{"start": 0}], bytes(32000)))

    def test_alignment_warning_preserves_the_transcript_for_selection(self):
        class Recognizer:
            def __init__(self, *_args): pass
            def SetWords(self, _value): pass
            def AcceptWaveform(self, _block): return False
            def FinalResult(self):
                return json.dumps({"text": "garimpo", "result": [{"start": 0.4, "end": 1.0, "word": "garimpo"}]})
        backend = self.backend()
        backend.grammar = lambda _grammar: "[]"
        out = io.BytesIO()
        with wave.open(out, "wb") as wav:
            wav.setnchannels(1); wav.setsampwidth(2); wav.setframerate(16000)
            wav.writeframes(struct.pack("<h", 12000) * 16000)
        with patch.dict("sys.modules", {"vosk": types.SimpleNamespace(KaldiRecognizer=Recognizer)}):
            result = backend.recognize(out.getvalue(), {})
        self.assertEqual("garimpo", result["text"])
        self.assertIsNone(result["blocked"])
        self.assertEqual("uncovered-prefix", result["coverage_warning"])

    def test_whisper_keeps_raw_text_and_confidence_when_filter_discards_words(self):
        class Samples:
            def astype(self, _kind): return self
            def __truediv__(self, _scale): return self
        segment = types.SimpleNamespace(text=" caçar ", tokens=[1, 2], no_speech_prob=0.8, avg_logprob=-1.2)
        backend = WhisperBackend.__new__(WhisperBackend)
        backend.model = types.SimpleNamespace(transcribe=lambda *_a, **_kw: (iter([segment]), types.SimpleNamespace(duration_after_vad=0.7)))
        backend.beam_size=3; backend.hints="none"
        out=io.BytesIO()
        with wave.open(out,"wb") as wav:
            wav.setnchannels(1);wav.setsampwidth(2);wav.setframerate(16000);wav.writeframes(bytes(6400))
        with patch.dict(sys.modules, {"numpy":types.SimpleNamespace(frombuffer=lambda *_a, **_kw:Samples(),float32=float)}):
            result=backend.recognize(out.getvalue(),"")
        self.assertEqual("",result["text"])
        self.assertEqual("caçar",result["raw_text"])
        self.assertEqual("all_segments_below_confidence_threshold",result["diagnostics"]["filterReason"])
        self.assertEqual(0.8,result["diagnostics"]["segments"][0]["noSpeechProbability"])

    def test_endpoint_results_do_not_drop_a_negative_prefix(self):
        class Recognizer:
            def __init__(self, *_args): self.count = 0
            def SetWords(self, _value): pass
            def AcceptWaveform(self, _block):
                self.count += 1
                return self.count == 1
            def Result(self): return json.dumps({"text": "não", "result": [{"start": 0.03, "end": 0.3, "word": "não"}]})
            def FinalResult(self): return json.dumps({"text": "arremessar agora", "result": [{"start": 0.3, "end": 1.0, "word": "arremessar"}]})
        backend = self.backend()
        backend.grammar = lambda _grammar: "[]"
        out = io.BytesIO()
        with wave.open(out, "wb") as wav:
            wav.setnchannels(1); wav.setsampwidth(2); wav.setframerate(16000)
            wav.writeframes(struct.pack("<h", 12000) * 16000)
        with patch.dict("sys.modules", {"vosk": types.SimpleNamespace(KaldiRecognizer=Recognizer)}):
            result = backend.recognize(out.getvalue(), {})
        self.assertEqual("não arremessar agora", result["text"])
        self.assertEqual("não arremessar agora", result["raw_text"])
        self.assertIsNone(result["blocked"])


if __name__ == "__main__":
    unittest.main()
