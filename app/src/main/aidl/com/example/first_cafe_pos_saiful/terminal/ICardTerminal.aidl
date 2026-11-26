package com.example.first_cafe_pos_saiful.terminal;

import com.example.first_cafe_pos_saiful.terminal.ICardCallback;

interface ICardTerminal {
    void charge(long amountPoisha, String ref, ICardCallback cb);
    String queryStatus(String ref);
    int attempts(String ref);
}
