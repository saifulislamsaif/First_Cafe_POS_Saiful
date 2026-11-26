package com.example.first_cafe_pos_saiful.terminal;

oneway interface ICardCallback {
    void onApproved(String authCode);
    void onDeclined(String reason);
}
