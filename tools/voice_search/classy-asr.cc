// classy-asr: keeps one offline recogniser loaded and recognises WAV files on request.
// Protocol (lines): stdout "READY" after the model load. Then for each stdin line with a WAV path:
// stdout "OK <text>" or "ERR <reason>". "QUIT" or the end of stdin stops the program.
#include <stdio.h>

#include <iostream>
#include <string>
#include <vector>

#include "sherpa-onnx/csrc/offline-recognizer.h"
#include "sherpa-onnx/csrc/parse-options.h"
#include "sherpa-onnx/csrc/wave-reader.h"

static std::string OneLine(std::string s) {
  for (auto &c : s) {
    if (c == '\n' || c == '\r') c = ' ';
  }
  return s;
}

int main(int argc, char *argv[]) {
  sherpa_onnx::ParseOptions po("classy-asr: recognises WAV files named on stdin, one path a line.");
  sherpa_onnx::OfflineRecognizerConfig config;
  config.Register(&po);
  po.Read(argc, argv);
  if (!config.Validate()) {
    fprintf(stdout, "ERR config\n");
    fflush(stdout);
    return 2;
  }
  sherpa_onnx::OfflineRecognizer recognizer(config);
  fprintf(stdout, "READY\n");
  fflush(stdout);

  std::string line;
  while (std::getline(std::cin, line)) {
    while (!line.empty() && (line.back() == '\r' || line.back() == ' ')) line.pop_back();
    if (line.empty()) continue;
    if (line == "QUIT") break;
    int32_t rate = -1;
    bool ok = false;
    std::vector<float> samples = sherpa_onnx::ReadWave(line, &rate, &ok);
    if (!ok || samples.empty()) {
      fprintf(stdout, "ERR wav\n");
      fflush(stdout);
      continue;
    }
    auto s = recognizer.CreateStream();
    s->AcceptWaveform(rate, samples.data(), samples.size());
    recognizer.DecodeStream(s.get());
    fprintf(stdout, "OK %s\n", OneLine(s->GetResult().text).c_str());
    fflush(stdout);
  }
  return 0;
}
