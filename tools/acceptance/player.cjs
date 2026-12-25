// Run only against the disposable loopback server described in ACCEPTANCE.md.
// "run" uses ordinary game packets. The optional fixture is invoked separately from the console.
const { createBot } = require('mineflayer')
const { Vec3 } = require('vec3')
const assert = require('node:assert/strict')
const bot = createBot({ host: '127.0.0.1', port: 28547, username: 'AuditTester',
  version: '1.21.1', auth: 'offline', hideErrors: false })

bot.on('messagestr', m => console.log(m))
bot.on('kicked', m => console.error(m))
bot.once('spawn', () => console.log('READY', bot.username, bot.player.uuid))
bot.on('end', () => process.exit())
const pause = ms => new Promise(resolve => setTimeout(resolve, ms))
async function command (cmd) {
  bot.chat('/' + cmd)
  await pause(450)
}

async function run () {
  await command('gamemode creative')
  await command('fill -4 64 -4 4 64 4 stone')
  await command('fill -4 65 -4 4 68 4 air')
  await command('tp @s 0.5 65 0.5')
  await pause(800)
  const up = new Vec3(0, 1, 0)
  for (const [x, mode, id] of [[1, 'survival', 'dirt'], [-1, 'creative', 'glass'], [0, 'creative', 'oak_door']]) {
    const pos = new Vec3(x, 65, -2)
    await command('gamemode ' + mode)
    await command('item replace entity @s weapon.mainhand with ' + id + ' 1')
    assert.equal(bot.heldItem.name, id)
    assert.equal(bot.blockAt(pos).name, 'air')
    await bot.placeBlock(bot.blockAt(pos.minus(up)), up)
    await pause(450)
    assert.equal(bot.blockAt(pos).name, id)
    console.log('PLACED', mode, pos, id)
    if (id === 'oak_door') {
      assert.equal(bot.blockAt(pos.plus(up)).name, id)
    } else {
      await bot.dig(bot.blockAt(pos))
      await pause(500)
      assert.equal(bot.blockAt(pos).name, 'air')
      console.log('REMOVED', mode, pos, id)
    }
  }
  console.log('PASS 5 player operations, 6 affected cells')
}

let running = false
require('node:readline').createInterface({ input: process.stdin }).on('line', async line => {
  if (line === 'quit') return bot.quit()
  if (line !== 'run') return bot.chat(line)
  if (running) return
  running = true
  try { await run() } catch (err) { console.error('FAIL', err) } finally { running = false }
})
