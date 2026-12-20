/* Pactboard client behaviours: no dependencies, no inline handlers (CSP: script-src 'self'). */
(function () {
  "use strict";

  /* ------------------------------------------------------------ password */
  document.querySelectorAll("[data-toggle-password]").forEach(function (button) {
    var target = document.getElementById(button.getAttribute("data-toggle-password"));
    if (!target) return;
    button.addEventListener("click", function () {
      var revealed = target.getAttribute("type") === "text";
      target.setAttribute("type", revealed ? "password" : "text");
      button.textContent = revealed ? "Show" : "Hide";
      button.setAttribute("aria-pressed", revealed ? "false" : "true");
      button.setAttribute("aria-label", revealed ? "Show password" : "Hide password");
      target.focus();
    });
  });

  /* ------------------------------------------- confirm + busy form submit */
  document.querySelectorAll("form").forEach(function (form) {
    form.addEventListener("submit", function (event) {
      var confirmText = form.getAttribute("data-confirm");
      if (confirmText && !window.confirm(confirmText)) {
        event.preventDefault();
        return;
      }
      if (form.getAttribute("data-submitting") === "true") {
        event.preventDefault();
        return;
      }
      form.setAttribute("data-submitting", "true");
      var button = form.querySelector('button[type="submit"]');
      if (button) {
        var busy = button.getAttribute("data-busy-label");
        if (busy) button.textContent = busy;
        window.setTimeout(function () {
          button.disabled = true;
          button.setAttribute("aria-busy", "true");
        }, 0);
      }
    });
  });

  window.addEventListener("pageshow", function () {
    document.querySelectorAll("form[data-submitting]").forEach(function (form) {
      form.removeAttribute("data-submitting");
      form.querySelectorAll('button[type="submit"]').forEach(function (button) {
        button.disabled = false;
        button.removeAttribute("aria-busy");
        var label = button.getAttribute("data-idle-label");
        if (label) button.textContent = label;
      });
    });
  });

  document.querySelectorAll("button[data-busy-label]").forEach(function (button) {
    button.setAttribute("data-idle-label", button.textContent);
  });

  /* ------------------------------------------------------- demo autofill */
  document.querySelectorAll("[data-demo-fill]").forEach(function (button) {
    button.addEventListener("click", function () {
      var email = document.getElementById("email");
      var password = document.getElementById("password");
      if (email) email.value = button.getAttribute("data-demo-email") || "";
      if (password) password.value = button.getAttribute("data-demo-password") || "";
      (password || email || button).focus();
    });
  });

  /* -------------------------------------------------- auto-submit toolbars */
  document.querySelectorAll("form[data-auto-submit] select").forEach(function (select) {
    select.addEventListener("change", function () {
      var form = select.form;
      if (!form) return;
      if (typeof form.requestSubmit === "function") form.requestSubmit();
      else form.submit();
    });
  });

  /* ------------------------------------------------------- pact hash preview */
  function rotateRight(value, bits) {
    return (value >>> bits) | (value << (32 - bits));
  }

  var SHA256_CONSTANTS = [
    0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5,
    0xd807aa98, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174,
    0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
    0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147, 0x06ca6351, 0x14292967,
    0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
    0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070,
    0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
    0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208, 0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2
  ];

  function sha256Hex(text) {
    var bytes = new TextEncoder().encode(text);
    var length = bytes.length;
    var paddedLength = ((length + 9 + 63) >> 6) << 6;
    var padded = new Uint8Array(paddedLength);
    padded.set(bytes);
    padded[length] = 0x80;
    var view = new DataView(padded.buffer);
    var bitLength = length * 8;
    view.setUint32(paddedLength - 8, Math.floor(bitLength / 4294967296), false);
    view.setUint32(paddedLength - 4, bitLength >>> 0, false);

    var hash = [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19];
    var schedule = new Uint32Array(64);

    for (var offset = 0; offset < paddedLength; offset += 64) {
      for (var i = 0; i < 16; i++) schedule[i] = view.getUint32(offset + i * 4, false);
      for (var j = 16; j < 64; j++) {
        var s0 = rotateRight(schedule[j - 15], 7) ^ rotateRight(schedule[j - 15], 18) ^ (schedule[j - 15] >>> 3);
        var s1 = rotateRight(schedule[j - 2], 17) ^ rotateRight(schedule[j - 2], 19) ^ (schedule[j - 2] >>> 10);
        schedule[j] = (schedule[j - 16] + s0 + schedule[j - 7] + s1) >>> 0;
      }

      var a = hash[0], b = hash[1], c = hash[2], d = hash[3];
      var e = hash[4], f = hash[5], g = hash[6], h = hash[7];

      for (var k = 0; k < 64; k++) {
        var sigma1 = rotateRight(e, 6) ^ rotateRight(e, 11) ^ rotateRight(e, 25);
        var choice = (e & f) ^ (~e & g);
        var temp1 = (h + sigma1 + choice + SHA256_CONSTANTS[k] + schedule[k]) >>> 0;
        var sigma0 = rotateRight(a, 2) ^ rotateRight(a, 13) ^ rotateRight(a, 22);
        var majority = (a & b) ^ (a & c) ^ (b & c);
        var temp2 = (sigma0 + majority) >>> 0;
        h = g;
        g = f;
        f = e;
        e = (d + temp1) >>> 0;
        d = c;
        c = b;
        b = a;
        a = (temp1 + temp2) >>> 0;
      }

      hash[0] = (hash[0] + a) >>> 0;
      hash[1] = (hash[1] + b) >>> 0;
      hash[2] = (hash[2] + c) >>> 0;
      hash[3] = (hash[3] + d) >>> 0;
      hash[4] = (hash[4] + e) >>> 0;
      hash[5] = (hash[5] + f) >>> 0;
      hash[6] = (hash[6] + g) >>> 0;
      hash[7] = (hash[7] + h) >>> 0;
    }

    return hash
      .map(function (word) {
        return ("00000000" + word.toString(16)).slice(-8);
      })
      .join("");
  }

  window.pactboardSha256 = sha256Hex;

  document.querySelectorAll("[data-hash-source]").forEach(function (preview) {
    var source = document.getElementById(preview.getAttribute("data-hash-source"));
    var output = preview.querySelector("#pact-hash");
    if (!source || !output) return;
    var update = function () {
      var value = source.value.trim();
      output.textContent = value ? sha256Hex(value) : "computed on publish";
    };
    source.addEventListener("input", update);
    update();
  });
})();
