module.exports = {
  testEnvironment: 'node',
  transform: { '^.+\\.tsx?$': ['ts-jest', { tsconfig: 'tsconfig.json', diagnostics: { warnOnly: false } }] },
  testMatch: ['**/src/__tests__/**/*.test.ts', '**/plugin/__tests__/**/*.test.ts'],
  moduleNameMapper: { '^react-native$': '<rootDir>/src/__tests__/react-native-mock.ts' },
};
