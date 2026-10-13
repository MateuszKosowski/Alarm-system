package pl.schoolalarm.backend.controller;

final class Base32TestDecoder {
    private Base32TestDecoder() {
    }

    static byte[] decode(String encoded) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
        byte[] decoded = new byte[encoded.length() * 5 / 8];
        int buffer = 0;
        int bits = 0;
        int output = 0;
        for (char character : encoded.toCharArray()) {
            int value = alphabet.indexOf(character);
            if (value < 0) {
                throw new IllegalArgumentException("Unexpected Base32 setup secret");
            }
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                decoded[output++] = (byte) (buffer >> bits);
            }
        }
        return decoded;
    }
}
