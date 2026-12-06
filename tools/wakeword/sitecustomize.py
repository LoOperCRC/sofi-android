# Teach pronouncing the wake-word tokens so openwakeword's
# generate_adversarial_texts never needs the (dead) DeepPhonemizer download.
try:
    import pronouncing
    _orig_phones_for_word = pronouncing.phones_for_word
    _EXTRA = {
        "sofi": ["S OW1 F IY0"],
        "lumos": ["L UW1 M OW0 S"],
        "lumus": ["L UW1 M AH0 S"],
        "lúmos": ["L UW1 M OW0 S"],
        "lunes": ["L UW1 N EH0 S"],
        "lumbre": ["L UW1 M B R EH0"],
        "humos": ["UW1 M OW0 S"],
        "lujos": ["L UW1 HH OW0 S"],
        "lumbar": ["L UW1 M B AA0 R"],
        "lupa": ["L UW1 P AH0"],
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
