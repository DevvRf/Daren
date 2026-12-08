# Third-party notices

## Black Hole Fragment Shader

Game Suite's Game Card transition includes an adapted mobile black-hole fragment shader derived from:

- Project: `Blackhole-sim-v1`
- Author: Vivek G (`vivekg006`)
- Original file: `blackhole_mobile.frag`
- Source: https://github.com/vivekg006/Blackhole-sim-v1
- License: MIT

The upstream shader's mobile gravitational-lensing and accretion-disk ray-marching approach has been adapted for Game Suite with a reduced iteration count, time-animated accretion flow, a starfield, sci-fi power-wrap rings, and a five-second transition envelope. The adaptation is stored at `app/src/main/res/raw/blackhole_transition.frag`.

Copyright (c) 2026 Vivek G

MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## MLBB Hero Vision (optional Draft Helper visual recognition model)

The Draft Helper visual-recognition integration uses the UINT8 dynamic ONNX model and companion label/retrieval metadata published by `sansaks-jpg/mlbb-hero-vision` (`https://huggingface.co/sansaks/mlbb-hero-vision`). The model and its inference/training code are released under the MIT License. Model files are downloaded on first use into the app-private files directory; they are not bundled into the APK. Mobile Legends: Bang Bang hero names and visual likenesses remain the property of MOONTON Games.

MIT License notice:

Copyright (c) 2026 sansaks-jpg

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.


THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
