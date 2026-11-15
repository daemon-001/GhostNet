module.exports = {
  root: true,
  extends: '@react-native',
  // Gradle and CMake outputs contain generated JS (e.g. test reports); never lint them.
  ignorePatterns: ['android/**/build/**', 'android/**/.cxx/**', 'android/build/**'],
};
