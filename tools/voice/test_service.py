"""Audio protocol tests without loading a speech model or using a microphone."""
import base64
import io
import json
import unittest
import wave
from service import decode_audio, MAX_BODY


def payload(rate=16000, channels=1, frames=3200):
    out = io.BytesIO()
    with wave.open(out, "wb") as wav:
        wav.setnchannels(channels)
        wav.setsampwidth(2)
        wav.setframerate(rate)
        wav.writeframes(bytes(frames * channels * 2))
    return json.dumps({"audio": base64.b64encode(out.getvalue()).decode()}).encode()


class AudioProtocolTest(unittest.TestCase):
    def test_valid_wave_round_trip(self):
        self.assertTrue(decode_audio(payload()).startswith(b"RIFF"))

    def test_rejects_wrong_format_or_duration(self):
        for data in (payload(rate=44100), payload(channels=2), payload(frames=100), payload(frames=128001)):
            with self.subTest(size=len(data)), self.assertRaises(ValueError):
                decode_audio(data)

    def test_rejects_invalid_requests(self):
        for data in (b"{}", b"not json", b'{"audio":"@@@"}', b"x" * (MAX_BODY + 1)):
            with self.subTest(size=len(data)), self.assertRaises((ValueError, KeyError)):
                decode_audio(data)


if __name__ == "__main__":
    unittest.main()
