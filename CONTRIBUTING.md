# Contributing to VerbaEdge

We welcome contributions to improve on-device AI efficiency, speech synthesis quality, DSP algorithms, and the Android user experience.

## Development Workflow

1. Fork and clone the repository with submodules:
   ```bash
   git clone --recursive https://github.com/<your-username>/VerbaEdge.git
   cd VerbaEdge
   ```
2. Build the project locally:
   ```bash
   ./gradlew assembleProdDebug
   ```
3. Format code before committing:
   ```bash
   ./gradlew spotlessApply
   ```
4. Verify all unit tests pass:
   ```bash
   ./gradlew testProdDebugUnitTest
   ```
5. Submit a pull request with a description of the changes.
