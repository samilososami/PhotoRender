# Third-party notices

PhotoRender's original application code, website, benchmark generator and original synthetic artwork are under the MIT license. Third-party components retain their own licenses:

- **MiDaS v2.1 Mobile** — Intel ISL, official EfficientNet-Lite3 TFLite release. See the [MIT license](app/src/main/assets/reconstruction/MiDaS-LICENSE.txt) and [model attribution](app/src/main/assets/reconstruction/MODEL.txt).
- **OpenCV 4.12.0** — Apache-2.0, [license](https://github.com/opencv/opencv/blob/4.12.0/LICENSE).
- **LiteRT 1.4.2** — Apache-2.0, [license](https://github.com/google-ai-edge/LiteRT/blob/main/LICENSE).
- **AndroidX libraries** — Apache-2.0, [license](https://source.android.com/docs/setup/about/licenses).
- **ARCore SDK** — Google, [ARCore terms](https://developers.google.com/ar/develop/terms). ARCore tracking is optional and its system service is separate from PhotoRender.
- **Lato** — SIL Open Font License 1.1, [notice](app/src/main/assets/type/Lato-OFL.txt). Website font notices are in [site/assets/fonts](site/assets/fonts/).
- The optional real TUM RGB-D evaluation dataset is separately licensed CC BY 4.0; sample photographs are not included in the repository or release. See [dataset provenance](tests/README.md#physical-dataset-tum-rgb-d--freiburg-1-desk).
- Depth Anything V2 Small / Qualcomm's export was evaluated as a research comparison but is **not included** in the release; [model study](docs/AI-MODELS.md) lists its source and license chain.

PhotoRender is an independent project. No affiliation, endorsement or certification from the above projects, Sony, Samsung, Polycam or KIRI Engine is implied.
