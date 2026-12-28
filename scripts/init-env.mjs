// .env.example을 복사하고 빈 비밀값을 무작위로 채운다. 이미 .env가 있으면 건드리지 않는다.
import { randomBytes } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';

const root = new URL('../', import.meta.url);
const secrets = {
  MYSQL_PASSWORD: randomBytes(18).toString('hex'),
  TARGET_ACCOUNT_KEY: randomBytes(32).toString('base64'),
  JWT_SECRET: randomBytes(32).toString('base64'),
};
let text = readFileSync(new URL('.env.example', root), 'utf8');
for (const [name, value] of Object.entries(secrets)) text = text.replace(new RegExp(`^${name}=$`, 'm'), `${name}=${value}`);
try {
  writeFileSync(new URL('.env', root), text, { flag: 'wx' });
  console.log('.env를 만들었습니다.');
} catch (e) {
  if (e.code !== 'EEXIST') throw e;
  console.log('.env가 이미 있어 그대로 두었습니다.');
}
