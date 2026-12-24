// Returns the tag ID and the result text once RTA shows a result, otherwise null.
(function () {
  var input = document.getElementById('nolTagId');
  if (!input) return null;
  var result = input.closest('.h23_widget').querySelector('.h23_widget_result');
  if (!result || result.classList.contains('hide')) return null;
  var text = result.innerText.trim();
  return text ? { tag: input.value, text: text } : null;
})()
