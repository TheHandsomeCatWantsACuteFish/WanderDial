// Only the packaged page may offer a locally generated JSON backup.
module.exports = function saveBackup(event,item,source,player) {
  if (!player || source !== player || source.getURL() !== 'wanderdial://app/index.html' ||
      !item.getURL().startsWith('blob:wanderdial://app/') || item.getMimeType() !== 'application/json' ||
      item.getFilename() !== 'WanderDial-backup.json' || item.getTotalBytes() > 4194304)
    return event.preventDefault()
  item.setSaveDialogOptions({filters:[{name:'JSON',extensions:['json']}]})
}
