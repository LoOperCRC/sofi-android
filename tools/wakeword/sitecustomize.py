# Teach pronouncing the wake-word tokens so openwakeword's
# generate_adversarial_texts never needs the (dead) DeepPhonemizer download.
try:
    import pronouncing
    _orig_phones_for_word = pronouncing.phones_for_word
    _EXTRA = {
        "sofi": ["S OW1 F IY0"],
        "sofia": ["S OW0 F IY1 AH0"],
        "sofía": ["S OW0 F IY1 AH0"],
    }
    def phones_for_word(word):
        r = _orig_phones_for_word(word)
        if r:
            return r
        return _EXTRA.get(word.lower(), [])
    pronouncing.phones_for_word = phones_for_word
except Exception:
    pass
